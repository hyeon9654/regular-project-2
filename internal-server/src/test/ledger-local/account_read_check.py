"""Account metadata reads: fixture JWT identities, actual mTLS and disposable databases."""
import ssl
from mtls_read import core_request


def exercise_accounts(directory, edge, core, customer, identities, http, sql, internal, external, stop_core):
    checks = 0
    path = '/api/customer/accounts'

    def expect(actual, expected, label):
        nonlocal checks
        if actual != expected:
            raise AssertionError(f'{label}: expected {expected!r}, got {actual!r}')
        checks += 1

    def get(auth=customer, suffix=''):
        return http(edge, 'GET', path + suffix, headers=auth)

    def source(member):
        return [{'accountId': int(row.split('|')[0]), 'accountNo': row.split('|')[1]}
                for row in sql(internal, f'SELECT account_id,account_no FROM account WHERE member_id={member} ORDER BY account_id').splitlines()]

    sql(internal, "INSERT INTO member(member_id,member_no,name,birth_date,created_at,password_hash) OVERRIDING SYSTEM VALUE VALUES(10001,'M-002711','fixture-single','2000-01-01',CURRENT_TIMESTAMP,'fixture'); INSERT INTO account(member_id,account_no,password_hash,created_at) VALUES(10001,'110-11001','fixture',CURRENT_TIMESTAMP)")
    single_status, single_rows, _ = core_request(directory, core, '/internal/accounts', member='10001')
    expect((single_status, single_rows), (200, source(10001)), 'single owned account over mTLS')
    expect(len(source(10001)), 1, 'exactly one account fixture')
    expected = source(7)
    expect(get(), (200, expected), 'owned accounts over real mTLS')
    expect(len(expected) > 1, True, 'multiple owned accounts')
    expect(get(identities['other']), (200, source(8)), 'other identity sees only own accounts')
    expect(get(identities['empty']), (200, []), 'customer without accounts')
    for auth, code in (({}, 401), ({'Authorization': 'Bearer invalid'}, 401), (identities['staff'], 403)):
        expect(get(auth)[0], code, 'JWT and role protection')
    expect(get({**customer, 'X-Fink-Member': '8'}, '?memberId=8'), (200, expected), 'spoofed customer member ignored')
    for row in expected:
        expect(set(row), {'accountId', 'accountNo'}, 'public field allowlist')

    # The fixture loads the existing creation controller/service, not a replacement.
    # Temporary grants affect only this disposable cluster's role.
    sql(internal, 'GRANT SELECT ON member TO fink_ledger_app; GRANT INSERT ON account TO fink_ledger_app; GRANT USAGE ON SEQUENCE account_account_id_seq TO fink_ledger_app')
    count_before = sql(external, 'SELECT (SELECT count(*) FROM account),(SELECT count(*) FROM ledger)')
    status, opened, _ = core_request(directory, core, '/internal/accounts',
                                    body={'memberId': 7, 'passwordHash': 'fixture-hash-not-a-password'})
    expect(status, 201, 'existing creation controller and service')
    expect(set(opened), {'accountId', 'accountNo'}, 'existing internal creation response preserved')
    fresh = opened['accountId']
    expect(get(), (200, source(7)), 'new account visible immediately')
    expect({'accountId': fresh, 'accountNo': opened['accountNo']} in get()[1], True, 'new ID is selectable')
    expect(sql(external, f'SELECT count(*) FROM account WHERE account_id={fresh}'), '0', 'no DB1 account copy')
    status, error = http(edge, 'GET', f'/api/customer/transfers/accounts/{fresh}/balance/copy', headers=customer)
    expect((status, error.get('code')), (404, 'RESOURCE_NOT_FOUND'), 'copy missing is not zero')
    status, live = http(edge, 'GET', f'/api/customer/transfers/accounts/{fresh}/balance', headers=customer)
    expect((status, live['balanceAfter'], live['txNo']), (200, 0, None), 'actual new account zero is distinct')
    expect(sql(external, 'SELECT (SELECT count(*) FROM account),(SELECT count(*) FROM ledger)'), count_before,
           'GET does not write DB1 copies')

    for member in (None, 'abc', ('7', '8')):
        expect(core_request(directory, core, '/internal/accounts', member=member)[0], 403, 'trusted member context required')
    expect(core_request(directory, core, '/internal/accounts', member='7', cert='wrong-name')[0], 403, 'wrong server CN')
    for cert in (None, 'wrong-ca'):
        try:
            core_request(directory, core, '/internal/accounts', member='7', cert=cert)
        except ssl.SSLError:
            expect(True, True, 'untrusted TLS client blocked')
        else:
            raise AssertionError('TLS client unexpectedly accepted')
    expect(core_request(directory, core, '/internal/accounts', member='7', auth=customer['Authorization'])[0],
           403, 'customer JWT cannot replace server identity')

    # Projection must work with no permission to read account.password_hash or created_at.
    sql(internal, 'REVOKE SELECT ON account FROM fink_ledger_app; GRANT SELECT(account_id,account_no,member_id) ON account TO fink_ledger_app')
    try:
        expect(get(), (200, source(7)), 'query excludes private columns')
        sql(internal, 'REVOKE SELECT(account_id,account_no,member_id) ON account FROM fink_ledger_app')
        status, error = get()
        expect((status, error.get('code')), (503, 'LEDGER_DOWN'), 'DB2 failure is not empty list')
    finally:
        sql(internal, 'GRANT SELECT ON account TO fink_ledger_app')
    stop_core()
    status, error = get()
    expect((status, error.get('code')), (503, 'LEDGER_DOWN'), 'server2 outage is not empty list')
    print(f'Account metadata assertions passed: {checks}', flush=True)
    return checks
