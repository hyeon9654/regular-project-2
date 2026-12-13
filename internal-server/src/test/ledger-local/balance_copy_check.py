"""격리 DB1/DB2에서 사본 잔액, 지연 및 복구를 HTTP로 검증한다."""


def exercise_balance_copy(edge, customer, other, sql, internal, external, http, seed_account, stop_core):
    checks = 0
    root = "/api/customer/transfers"

    def expect(actual, expected, label):
        nonlocal checks
        if actual != expected:
            raise AssertionError(f"{label}: expected {expected!r}, got {actual!r}")
        checks += 1

    def account(no, member=7):
        return int(sql(internal, f"""INSERT INTO account(member_id,account_no,password_hash,created_at)
            VALUES ({member},'{no}',crypt('1234',gen_salt('bf',10)),CURRENT_TIMESTAMP) RETURNING account_id"""))

    sender, receiver = account('110-8100'), account('110-8200', 8)
    missing = account('110-8300')
    seed_account(sender)

    def get(account_id=sender, auth=customer, copy=True):
        return http(edge, 'GET', f'{root}/accounts/{account_id}/balance' + ('/copy' if copy else ''), headers=auth)

    def error(account_id, status, code, auth=customer):
        actual, body = get(account_id, auth)
        expect((actual, body.get('code')), (status, code), f'error {account_id}')

    def copied(account_id, amount, auth=customer):
        status, body = get(account_id, auth)
        expect(status, 200, 'copy status')
        expect((body['accountId'], body['balanceAfter'], body['source']),
               (account_id, amount, 'DB1_COPY'), 'copy identity and balance')
        stored = sql(external, f"""SELECT entry_id,tx_no,occurred_at,created_at FROM ledger
            WHERE account_id={account_id} ORDER BY entry_id DESC LIMIT 1""").split('|')
        expect((body['entryId'], body['txNo']), (int(stored[0]), stored[1]), 'latest entry identity')
        # PostgreSQL/JSON 직렬화의 소수점 자리수 차이만 정규화한다.
        from datetime import datetime
        expect((datetime.fromisoformat(body['occurredAt']), datetime.fromisoformat(body['copiedAt'])),
               (datetime.fromisoformat(stored[2]), datetime.fromisoformat(stored[3])), 'original and copy times')
        return body

    def post(number, kind, amount, **extra):
        return http(edge, 'POST', root, dict(requestNo=number, accountId=sender,
                    requestType=kind, amount=amount, **extra), customer)

    error(sender, 404, 'LEDGER_COPY_NOT_FOUND')
    error(missing, 404, 'RESOURCE_NOT_FOUND')  # DB2에는 존재하지만 DB1 계좌 사본은 없다.
    error(9223372036854775807, 404, 'RESOURCE_NOT_FOUND')
    error(sender, 404, 'RESOURCE_NOT_FOUND', other)
    for invalid in (0, -1):
        error(invalid, 400, 'INVALID_ACCOUNT_ID')
    for invalid in ('abc', '9223372036854775808'):
        error(invalid, 400, 'INVALID_INPUT')
    expect(get(auth={})[0], 401, 'JWT required')

    sql(internal, f"INSERT INTO test_deposit_approval VALUES ('APPROVAL-BALANCE',7,{sender},20000)")
    expect(post('RQ-BAL-D', '입금', 20000, depositReference='APPROVAL-BALANCE')[0], 200, 'deposit')
    copied(sender, 20000)
    expect(post('RQ-BAL-W', '출금', 5000)[0], 200, 'withdrawal')
    copied(sender, 15000)
    expect(post('RQ-BAL-T', '이체', 1000, toAccountNo='110-8200')[0], 200, 'transfer')
    copied(sender, 14000)
    copied(receiver, 1000, other)
    expect((get(copy=False)[0], get(copy=False)[1]['balanceAfter']), (200, 14000), 'existing realtime API')

    # 사본 시각이 더 늦어도 entry_id가 작은 행으로 최신 잔액을 바꾸지 않는다.
    old_id = sql(external, f'SELECT min(entry_id) FROM ledger WHERE account_id={sender}')
    sql(external, f"""INSERT INTO ledger(entry_id,tx_no,account_id,entry_type,amount,balance_after,occurred_at)
        VALUES (-{old_id},'TX-BAL-OLDER',{sender},'입금',1,999999,'2099-01-01')""")
    copied(sender, 14000)

    # DB2 거래 성공 후 DB1 저장 실패: 사본은 이전 값, 실시간은 새 값이다.
    sql(external, f"""CREATE FUNCTION test_balance_copy_fail() RETURNS trigger LANGUAGE plpgsql AS $$
        BEGIN RAISE EXCEPTION 'fixture copy failure'; END; $$;
        CREATE TRIGGER test_balance_copy_fail BEFORE INSERT ON ledger FOR EACH ROW
        WHEN (NEW.account_id={sender}) EXECUTE FUNCTION test_balance_copy_fail();""")
    try:
        expect(post('RQ-BAL-RECOVER', '출금', 1000)[0], 503, 'copy failure')
        copied(sender, 14000)
        expect((get(copy=False)[0], get(copy=False)[1]['balanceAfter']), (200, 13000), 'realtime differs from stale copy')
    finally:
        sql(external, 'DROP TRIGGER test_balance_copy_fail ON ledger; DROP FUNCTION test_balance_copy_fail()')
    expect(post('RQ-BAL-RECOVER', '출금', 1000)[0], 200, 'same request recovery')
    restored = copied(sender, 13000)
    count = sql(internal, f'SELECT count(*) FROM ledger WHERE account_id={sender}')
    expect(post('RQ-BAL-RECOVER', '출금', 1000)[0], 200, 'replay')
    expect(sql(internal, f'SELECT count(*) FROM ledger WHERE account_id={sender}'), count, 'no duplicate debit')
    expect(copied(sender, 13000), restored, 'recovery preserves copy')
    expect(post('RQ-BAL-ZERO', '출금', 13000)[0], 200, 'withdraw to zero')
    final_copy = copied(sender, 0)

    for table in ('account', 'ledger'):
        sql(external, f'REVOKE SELECT ON {table} FROM fink_transfer_app')
        try:
            error(sender, 503, 'TRANSFER_STORE_NOT_READY' if table == 'account' else 'BALANCE_COPY_UNAVAILABLE')
        finally:
            sql(external, f'GRANT SELECT ON {table} TO fink_transfer_app')
    # 테이블 부재도 실제 개발 DB 대신 폐기되는 격리 클러스터에서만 재현한다.
    sql(external, 'ALTER TABLE account RENAME TO test_balance_account_hidden')
    try:
        error(sender, 503, 'TRANSFER_STORE_NOT_READY')
    finally:
        sql(external, 'ALTER TABLE test_balance_account_hidden RENAME TO account')
    sql(external, 'ALTER TABLE ledger RENAME TO test_balance_ledger_hidden')
    try:
        error(sender, 503, 'BALANCE_COPY_UNAVAILABLE')
    finally:
        sql(external, 'ALTER TABLE test_balance_ledger_hidden RENAME TO ledger')

    before = sql(external, 'SELECT (SELECT count(*) FROM ledger),(SELECT count(*) FROM transfer)')
    stop_core()
    expect(get(), (200, final_copy), 'copy available while server2 is stopped')
    expect(get(copy=False)[0], 503, 'realtime requires server2')
    expect(get(), (200, final_copy), 'no fallback or write after realtime failure')
    expect(sql(external, 'SELECT (SELECT count(*) FROM ledger),(SELECT count(*) FROM transfer)'), before,
           'copy reads leave ledger and requests unchanged')
    print('Balance copy: 20000 -> 15000 -> 14000/1000; failure copy/live=14000/13000; recovered=13000; zero=0; server2 stopped=200', flush=True)
    return checks
