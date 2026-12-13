"""거래 사본과 장애 복구는 양쪽 격리 DB의 원장 행을 비교한다."""
import base64


def exercise_copy(edge, core, customer, other, credential, sql, internal, external, http, proxy, seed_account):
    checks = 0
    path = "/api/customer/transfers"
    sender = int(sql(internal, """
        INSERT INTO account(member_id, account_no, password_hash, created_at)
        VALUES(7, '110-7100', crypt('1234',gen_salt('bf',10)), CURRENT_TIMESTAMP) RETURNING account_id
        """))
    receiver = int(sql(internal, """
        INSERT INTO account(member_id, account_no, password_hash, created_at)
        VALUES(8, '110-7200', crypt('1234',gen_salt('bf',10)), CURRENT_TIMESTAMP) RETURNING account_id
        """))
    seed_account(sender)

    def expect(actual, expected, label):
        nonlocal checks
        if actual != expected:
            raise AssertionError(f"{label}: expected {expected!r}, got {actual!r}")
        checks += 1

    def request(number, kind, amount, **extra):
        return dict(requestNo=number, accountId=sender, requestType=kind, amount=amount, **extra)

    def post(body, headers=customer):
        return http(edge, "POST", path, body, headers)

    def receipt(request_no):
        return sql(external, f"SELECT status FROM transfer WHERE request_no='{request_no}'")

    def balance():
        return sql(internal, f"SELECT balance_after FROM ledger WHERE account_id={sender} ORDER BY entry_id DESC LIMIT 1")

    def entries(db, ids, time_column):
        return sql(db, f"""
            SELECT entry_id, tx_no, account_id, entry_type, amount, balance_after,
                   counterparty_account_no, memo, {time_column}
            FROM ledger WHERE entry_id IN ({','.join(ids)}) ORDER BY entry_id
            """)

    def linked_ids(number):
        return sql(internal, f"""
            SELECT entry_id FROM ledger l JOIN ledger_request_link r
              ON l.tx_no IN (r.tx_no, r.recipient_tx_no) WHERE r.request_no='{number}' ORDER BY entry_id
            """).splitlines()

    def matching_posting(number, count, label):
        ids = linked_ids(number)
        expect(len(ids), count, f"{label} ledger row count")
        origin = entries(internal, ids, "created_at")
        expect(entries(external, ids, "occurred_at"), origin, f"{label} DB1 content equals DB2")

    sql(internal, f"INSERT INTO test_deposit_approval VALUES ('APPROVAL-COPY',7,{sender},20000)")
    deposit = request("RQ-COPY-D", "입금", 20000, depositReference="APPROVAL-COPY")
    expect(post(deposit)[0], 200, "deposit")
    matching_posting("RQ-COPY-D", 1, "deposit")
    expect(balance(), "20000", "funded balance")

    # COMMIT에서 링크 제약이 실패해 이미 실행한 원장 INSERT까지 롤백한다.
    sql(internal, """
        CREATE FUNCTION test_copy_core_commit_fail() RETURNS trigger LANGUAGE plpgsql AS $$
        BEGIN RAISE EXCEPTION 'fixture core commit failure'; END;
        $$;
        CREATE CONSTRAINT TRIGGER test_copy_core_commit_fail AFTER INSERT ON ledger_request_link
            DEFERRABLE INITIALLY DEFERRED FOR EACH ROW WHEN (NEW.request_no = 'RQ-COPY-ROLLBACK')
            EXECUTE FUNCTION test_copy_core_commit_fail();
        """)
    rollback = request("RQ-COPY-ROLLBACK", "출금", 5000)
    try:
        expect(post(rollback)[0], 503, "core commit failure")
    finally:
        sql(internal, "DROP TRIGGER test_copy_core_commit_fail ON ledger_request_link; DROP FUNCTION test_copy_core_commit_fail()")
    expect((linked_ids("RQ-COPY-ROLLBACK"), balance(), receipt("RQ-COPY-ROLLBACK")),
           ([], "20000", "처리중"), "core rollback kept 20000 and no link")
    before = len(proxy.posts)
    expect(post(rollback)[0], 503, "missing committed posting remains pending")
    expect(len(proxy.posts), before, "missing posting does not retry withdrawal")

    withdraw = request("RQ-COPY-W", "출금", 5000)
    expect(post(withdraw)[0], 200, "withdraw 5000")
    expect(balance(), "15000", "withdraw from 20000 leaves 15000")
    matching_posting("RQ-COPY-W", 1, "withdraw")

    transfer = request("RQ-COPY-T", "이체", 1000, toAccountNo="110-7200")
    expect(sql(external, f"SELECT count(*) FROM account WHERE account_id={receiver}"), "0", "new recipient not copied")
    # 수신 사본 INSERT만 실패시켜 같은 DB1 트랜잭션의 계좌·송신 사본까지 롤백되는지 확인한다.
    sql(external, f"""
        CREATE FUNCTION test_copy_insert_fail() RETURNS trigger LANGUAGE plpgsql AS $$
        BEGIN RAISE EXCEPTION 'fixture copy insert failure'; END;
        $$;
        CREATE TRIGGER test_copy_insert_fail BEFORE INSERT ON ledger FOR EACH ROW
          WHEN (NEW.account_id = {receiver}) EXECUTE FUNCTION test_copy_insert_fail();
        """)
    try:
        expect(post(transfer)[0], 503, "copy insert failure")
    finally:
        sql(external, "DROP TRIGGER test_copy_insert_fail ON ledger; DROP FUNCTION test_copy_insert_fail()")
    ids = linked_ids("RQ-COPY-T")
    expect((len(ids), balance(), receipt("RQ-COPY-T")), (2, "14000", "처리중"), "core committed both transfer rows")
    expect(entries(external, ids, "occurred_at"), "", "both copies rolled back")
    expect(sql(external, f"SELECT count(*) FROM account WHERE account_id={receiver}"), "0", "recipient account rolled back")

    before = len(proxy.posts)
    proxy.failed_posting = f"/internal/ledger/accounts/{sender}/requests/RQ-COPY-T/posting"
    try:
        expect(post(transfer)[0], 503, "network or server error on recovery")
        expect(receipt("RQ-COPY-T"), "처리중", "failed recovery stays pending")
    finally:
        proxy.failed_posting = None
    expect(post(transfer, other)[0], 404, "foreign customer cannot recover")
    restored = post(transfer)
    expect(restored[0], 200, "read-only recovery after copy failure")
    expect(post(transfer), restored, "replayed response unchanged")
    expect(len(proxy.posts), before, "recovery never sends a core POST")
    expect(set(restored[1]), {"requestNo", "status", "resultTxNo", "createdAt", "processedAt"},
           "customer response excludes recipient snapshot")
    matching_posting("RQ-COPY-T", 2, "paired transfer")
    for account, auth, expected in ((sender, customer, ("이체출금", -1000, 14000)),
                                    (receiver, other, ("이체입금", 1000, 1000))):
        status, history = http(edge, "GET", f"{path}/accounts/{account}/history", headers=auth)
        expect((status, history[0]["type"], history[0]["amount"], history[0]["after"]),
               (200, *expected), "new copy is visible via history")

    # 사본과 결과 상태 사이에 남은 동일 행은 재사용하고, 다른 행은 덮어쓰지 않는다.
    basic = base64.b64encode(("fink-external:" + credential).encode()).decode()
    core_headers = {"Authorization": "Basic " + basic, "X-Fink-Member": "7"}
    for suffix, delta in (("SAME", 0), ("MISMATCH", 1)):
        number = "RQ-COPY-" + suffix
        body = request(number, "출금", 100)
        sql(external, f"""
            INSERT INTO transfer(request_no,account_id,request_type,amount,status,created_at)
            VALUES ('{number}',{sender},'출금',100,'처리중',CURRENT_TIMESTAMP);
            INSERT INTO transfer_intent(request_no,member_id) VALUES ('{number}',7);
            """)
        status, original = http(core, "POST", "/internal/ledger/transfers", body, core_headers)
        expect(status, 200, "pre-existing committed request")
        entry_id = linked_ids(number)[0]
        statement = sql(internal, f"""
            SELECT format('INSERT INTO ledger(entry_id,tx_no,account_id,entry_type,amount,balance_after,occurred_at,created_at)
                           VALUES (%s,%L,%s,%L,%s,%s,%L,%L)',
                          entry_id,tx_no,account_id,entry_type,amount,balance_after+{delta},created_at,'2026-01-01')
            FROM ledger WHERE entry_id={entry_id}
            """)
        sql(external, statement)
        recovered, response = post(body)
        expect((recovered, response.get("resultTxNo") if not delta else response.get("code")),
               (200, original["txNo"]) if not delta else (503, "LEDGER_COPY_MISMATCH"), "existing copy identity check")
        expect(sql(external, f"SELECT balance_after, created_at FROM ledger WHERE entry_id={entry_id}"),
               f"{original['balanceAfter'] + delta}|2026-01-01 00:00:00", "existing copy untouched")
        expect(receipt(number), "처리중" if delta else "완료", "receipt follows copy comparison")

    print("Copy fixture: deposit 20000, rollback 20000, withdrawal 15000, transfer 14000/1000", flush=True)
    return checks
