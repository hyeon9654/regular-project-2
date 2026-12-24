"""전송 전후의 격리 JVM 중단과 전송 권한 커밋 실패를 검증한다."""
from http.client import RemoteDisconnected


def exercise_dispatch(sql, internal, external, edge, customer, http, start_crash_edge, proxy, seed_account):
    path = "/api/customer/transfers"
    checks = 0
    alternate = int(sql(internal, """
        INSERT INTO account(member_id, account_no, password_hash, created_at)
        VALUES(7, '110-7600', crypt('1234',gen_salt('bf',10)), CURRENT_TIMESTAMP) RETURNING account_id
        """))
    seed_account(alternate)

    def expect(actual, expected, label):
        nonlocal checks
        if actual != expected:
            raise AssertionError(f"{label}: expected {expected!r}, got {actual!r}")
        checks += 1

    def state(number):
        return sql(external, f"""
            SELECT status, coalesce(dispatch_stage,'NULL'), coalesce(fds_failure,'NULL'), attempts
            FROM transfer JOIN transfer_intent USING (request_no) WHERE request_no='{number}'
            """)

    def link_count(number):
        return sql(internal, f"SELECT count(*) FROM ledger_request_link WHERE request_no='{number}'")

    def post(body, port=edge):
        return http(port, "POST", path, body, customer)

    for boundary, number, stage in (
        ("after-reserve", "RQ-STAGE-RESERVED", "NOT_SENT"),
        ("after-fds", "RQ-STAGE-FDS", "NOT_SENT"),
        ("after-claim", "RQ-STAGE-CLAIMED", "POSSIBLY_SENT"),
    ):
        body = dict(requestNo=number, accountId=1, requestType="출금", amount=1)
        if stage == "NOT_SENT":
            body.update(requestType="이체", toAccountNo="110-2000")
        original_posts = len(proxy.posts)
        port, stop = start_crash_edge(boundary, number)
        try:
            post(body, port)
        except (RemoteDisconnected, ConnectionResetError, ConnectionAbortedError):
            stop(expected_exit=78)
        else:
            raise AssertionError(f"{boundary}: the fixture did not terminate mid-request")
        expect(state(number), f"처리중|{stage}|NULL|1", f"{boundary} durable stage")
        expect((len(proxy.posts), link_count(number)), (original_posts, "0"), "no core request before interruption")

        # 두 계좌 모두 같은 회원 소유이며, 원래 접수 내용과 달라야 409가 된다.
        for change in (dict(amount=2), dict(accountId=alternate)):
            status, reply = post({**body, **change})
            expect((status, reply.get("code")), (409, "REQUEST_CONFLICT"), "changed request blocked")
        expect(len(proxy.posts), original_posts, "conflicts cannot send")

        if stage == "NOT_SENT":
            status, reply = post(body)
            expect((status, reply.get("status")), (200, "완료"), "other JVM resumes a proven unsent request")
            expect((len(proxy.posts), link_count(number)), (original_posts + 1, "1"), "one request commits")
            expect(post(body), (200, reply), "completed request replay")
            expect(len(proxy.posts), original_posts + 1, "completed request adds no POST")
        else:
            status, reply = post(body)
            expect((status, reply.get("code")), (503, "RESULT_UNCONFIRMED"), "claimed but uncertain request stays pending")
            expect((state(number), len(proxy.posts), link_count(number)),
                   ("처리중|POSSIBLY_SENT|NULL|1", original_posts, "0"), "no automatic POST after claim")

    number = "RQ-STAGE-COMMIT-FAIL"
    body = dict(requestNo=number, accountId=1, requestType="출금", amount=1)
    sql(external, f"""
        CREATE FUNCTION test_dispatch_commit_failure() RETURNS trigger LANGUAGE plpgsql AS $$
        BEGIN RAISE EXCEPTION 'fixture dispatch commit failure'; END;
        $$;
        CREATE CONSTRAINT TRIGGER test_dispatch_commit_failure AFTER UPDATE ON transfer_intent
          DEFERRABLE INITIALLY DEFERRED FOR EACH ROW
          WHEN (NEW.request_no = '{number}' AND NEW.dispatch_stage = 'POSSIBLY_SENT')
          EXECUTE FUNCTION test_dispatch_commit_failure();
        """)
    original_posts = len(proxy.posts)
    try:
        status, reply = post(body)
        expect((status, reply.get("code")), (503, "RESULT_UNCONFIRMED"), "dispatch transaction commit fails")
        expect((state(number), len(proxy.posts), link_count(number)), ("처리중|NOT_SENT|NULL|1", original_posts, "0"),
               "rolled back dispatch marker cannot authorize POST")
    finally:
        sql(external, "DROP TRIGGER test_dispatch_commit_failure ON transfer_intent; DROP FUNCTION test_dispatch_commit_failure()")
    expect(post(body)[0], 200, "known unsent request resumes after DB1 recovers")
    expect((len(proxy.posts), link_count(number)), (original_posts + 1, "1"), "commit recovery sends only once")

    number = "RQ-STAGE-LEGACY"
    sql(external, f"""
        INSERT INTO transfer(request_no, account_id, request_type, amount, status, created_at)
        VALUES ('{number}',1,'출금',1,'처리중',CURRENT_TIMESTAMP);
        INSERT INTO transfer_intent(request_no, member_id) VALUES ('{number}',7);
        """)
    original_posts = len(proxy.posts)
    status, reply = post(dict(requestNo=number, accountId=1, requestType="출금", amount=1))
    expect((status, reply.get("code")), (503, "RESULT_UNCONFIRMED"), "legacy NULL stage is uncertain")
    expect((state(number), len(proxy.posts), link_count(number)), ("처리중|NULL|NULL|1", original_posts, "0"),
           "missing stage cannot authorize POST")
    return checks
