"""End-to-end midnight copies with real mTLS and disposable PostgreSQL."""
import ssl
import time
from concurrent.futures import ThreadPoolExecutor
from mtls_read import make_certs, bundle, core_request


def exercise_sync(temp,sql,internal,external,free_port,start_core,start_edge,customer,http,hold_lock):
    directory=temp / 'sync-mtls'
    make_certs(directory)
    core=free_port()
    core_properties=("--server.ssl.bundle=server2","--server.ssl.client-auth=need",*bundle(directory,'server2','core'))
    stop_core=start_core(core,core_properties)
    edge=free_port()
    props=("--fink.ledger.client.enabled=true","--fink.ledger.copy-sync.enabled=true",
           "--fink.ledger.copy-sync.page-size=2",f"--internal.url=https://localhost:{core}",*bundle(directory,'internal','edge'))
    stop_edge=start_edge(edge,props)
    checks=0
    def expect(actual,expected,label):
        nonlocal checks
        if actual != expected: raise AssertionError(f'{label}: expected {expected!r}, got {actual!r}')
        checks+=1
    def run(ok=True):
        status,result=http(edge,'GET','/api/customer/transfers/test/copy-sync',headers=customer)
        expect(status,200,'trigger status')
        expect(result['success'],ok,'sync success')
        return result
    def core_get(path,**kw):return core_request(directory,core,'/internal/ledger/copies'+path,**kw)
    def scalar(db,table):return int(sql(db,f'SELECT count(*) FROM {table}'))
    def equal_copies():
        expect(sql(external,'SELECT account_id,account_no,member_id,created_at FROM account ORDER BY account_id'),
               sql(internal,'SELECT account_id,account_no,member_id,created_at FROM account ORDER BY account_id'),'all account source fields')
        expect(sql(external,'SELECT entry_id,tx_no,account_id,entry_type,amount,balance_after,counterparty_account_no,memo,occurred_at FROM ledger ORDER BY entry_id'),
               sql(internal,'SELECT entry_id,tx_no,account_id,entry_type,amount,balance_after,counterparty_account_no,memo,created_at FROM ledger ORDER BY entry_id'),'all ledger source fields')
    # Allocate a never-used lower ID and commit a higher ID before it.
    empty=int(sql(internal,"INSERT INTO account(member_id,account_no,password_hash,created_at) VALUES(7,'110-8800','secret-hash',CURRENT_TIMESTAMP) RETURNING account_id"))
    populated=int(sql(internal,"INSERT INTO account(member_id,account_no,password_hash,created_at) VALUES(7,'110-8801','secret-hash',CURRENT_TIMESTAMP) RETURNING account_id"))
    low=int(sql(internal,"SELECT nextval(pg_get_serial_sequence('ledger','entry_id'))"))
    def insert_entry(number,tx,amount):
        # Unicode escapes keep this test portable across Windows shell code pages.
        sql(internal,f"INSERT INTO ledger(entry_id,tx_no,account_id,entry_type,amount,balance_after,created_at) OVERRIDING SYSTEM VALUE VALUES({number},'{tx}',{populated},'\uC785\uAE08',{amount},{amount},CURRENT_TIMESTAMP)")
    high=int(sql(internal,"SELECT nextval(pg_get_serial_sequence('ledger','entry_id'))"))
    insert_entry(high,'TX-SYNC-HIGH',300)
    first=run()
    expect(first['inserted'],scalar(internal,'account')+scalar(internal,'ledger'),'initial supply count')
    expect(first['accounts']>2 and first['entries']>2,True,'multiple pages')
    equal_copies()
    expect(sql(external,f'SELECT count(*) FROM account WHERE account_id={empty}'),'1','empty account supplied')
    saved=sql(external,'SELECT entry_id,created_at FROM ledger ORDER BY entry_id')
    repeat=run()
    expect(repeat['inserted'],0,'no duplicate inserts')
    expect(repeat['matched'],first['inserted'],'all existing rows matched')
    expect(sql(external,'SELECT entry_id,created_at FROM ledger ORDER BY entry_id'),saved,'first copy timestamps preserved')
    # Past gap is filled even though DB1 already has a higher entry_id.
    insert_entry(low,'TX-SYNC-PAST',200)
    expect(run()['inserted'],1,'past missing entry repaired')
    equal_copies()
    # Validate export fields and all-members authority without a member header.
    status,bounds,_=core_get('/bounds')
    expect(status,200,'server identity without fake member')
    status,rows,_=core_get(f"/accounts?after=0&upper={bounds['accountUpper']}&size=2")
    expect((status,set(rows[0])),(200,{'accountId','accountNo','memberId','createdAt'}),'account export allowlist')
    status,rows,_=core_get(f"/entries?after=0&upper={bounds['entryUpper']}&size=2")
    expect((status,set(rows[0])),(200,{'entryId','txNo','account','entryType','amount','balanceAfter','counterpartyAccountNo','memo','occurredAt'}),'ledger export allowlist')
    expect('password' in str(rows).lower(),False,'no password hash')
    expect(core_get('/bounds',auth=customer['Authorization'])[0],403,'customer JWT denied even with certificate')
    expect(core_get('/bounds',cert='wrong-name')[0],403,'wrong certificate CN denied')
    for cert in (None,'wrong-ca'):
        try: core_get('/bounds',cert=cert)
        except ssl.SSLError: expect(True,True,'untrusted certificate rejected')
        else: raise AssertionError('unexpected TLS acceptance')
    expect(core_get('/accounts?after=0&upper=100&size=501')[0],400,'bounded page size')
    expect(core_get('/entries?after=-1&upper=100&size=2')[0],400,'invalid cursor')
    expect(http(edge,'GET','/internal/ledger/copies/bounds',headers=customer)[0] in (403,404),True,'no customer export route')
    # A failed page rolls back every row in that page, not earlier committed pages.
    if scalar(internal,'account') % 2:
        sql(internal,"INSERT INTO account(member_id,account_no,password_hash,created_at) VALUES(7,'110-8899','fixture',CURRENT_TIMESTAMP)")
        run()
    first_new=int(sql(internal,"INSERT INTO account(member_id,account_no,password_hash,created_at) VALUES(7,'110-8898','fixture',CURRENT_TIMESTAMP) RETURNING account_id"))
    new_id=int(sql(internal,"INSERT INTO account(member_id,account_no,password_hash,created_at) VALUES(7,'110-8802','fixture',CURRENT_TIMESTAMP) RETURNING account_id"))
    sql(external,f"CREATE FUNCTION sync_insert_fail() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN RAISE EXCEPTION 'fixture'; END; $$; CREATE TRIGGER sync_insert_fail BEFORE INSERT ON account FOR EACH ROW WHEN (NEW.account_id={new_id}) EXECUTE FUNCTION sync_insert_fail()")
    try:
        failed=run(False)
        expect(failed['errors'],1,'insert failure recorded')
        expect(sql(external,f'SELECT count(*) FROM account WHERE account_id={new_id}'),'0','failed insert absent')
        expect(sql(external,f'SELECT count(*) FROM account WHERE account_id={first_new}'),'0','whole page rolled back')
    finally: sql(external,'DROP TRIGGER sync_insert_fail ON account; DROP FUNCTION sync_insert_fail()')
    expect(run()['inserted'],2,'insert retry recovers')
    # Mismatches are inserted only into the disposable copy fixture, never UPDATEd.
    mismatch=int(sql(internal,"INSERT INTO account(member_id,account_no,password_hash,created_at) VALUES(7,'110-8803','fixture',CURRENT_TIMESTAMP) RETURNING account_id"))
    sql(external,f"INSERT INTO account(account_id,account_no,member_id,created_at) VALUES({mismatch},'110-WRONG',7,'2026-01-01')")
    failed=run(False)
    expect((failed['mismatches'],failed['errors']),(1,0),'account mismatch reported')
    expect(sql(external,f'SELECT account_no FROM account WHERE account_id={mismatch}'),'110-WRONG','mismatch not overwritten')
    # Remove the intentionally corrupt fixture only; production code has no DELETE.
    sql(external,f'DELETE FROM account WHERE account_id={mismatch}')
    expect(run()['inserted'],1,'recovery after fixture repair')
    # A lower ID can remain uncommitted during a scan; the next complete scan repairs it.
    late=int(sql(internal,"SELECT nextval(pg_get_serial_sequence('ledger','entry_id'))"))
    newer=int(sql(internal,"SELECT nextval(pg_get_serial_sequence('ledger','entry_id'))"))
    insert_entry(newer,'TX-SYNC-NEWER',500)
    with ThreadPoolExecutor(max_workers=2) as pool:
        with hold_lock(881300):
            future=pool.submit(sql,internal,f"BEGIN; INSERT INTO ledger(entry_id,tx_no,account_id,entry_type,amount,balance_after,created_at) OVERRIDING SYSTEM VALUE VALUES({late},'TX-SYNC-LATE',{populated},'\uC785\uAE08',400,400,CURRENT_TIMESTAMP); SELECT pg_advisory_xact_lock(881300); COMMIT")
            for _ in range(100):
                if sql(internal,"SELECT count(*) FROM pg_locks WHERE locktype='advisory' AND objid=881300 AND NOT granted")=='1': break
                time.sleep(.05)
            else: raise AssertionError('late transaction did not block')
            run()
            expect(sql(external,f'SELECT count(*) FROM ledger WHERE entry_id={late}'),'0','uncommitted lower entry invisible')
        future.result(timeout=10)
    expect(run()['inserted'],1,'next full scan repairs late lower entry')
    # Existing pending receipts are not finalized merely by receiving copies.
    sql(external,f"INSERT INTO transfer(request_no,account_id,request_type,amount,status,created_at) VALUES('RQ-SYNC-PENDING',{populated},'\uC785\uAE08',1,'\uCC98\uB9AC\uC911',CURRENT_TIMESTAMP)")
    run()
    expect(sql(external,"SELECT result_tx_no IS NULL AND processed_at IS NULL FROM transfer WHERE request_no='RQ-SYNC-PENDING'"),'t','pending receipt unchanged')
    status,body=http(edge,'GET',f'/api/customer/transfers/accounts/{populated}/balance/copy',headers=customer)
    expect((status,body.get('balanceAfter')),(200,500),'DB1 balance reads synced copy')
    status,body=http(edge,'GET',f'/api/customer/transfers/accounts/{populated}/history',headers=customer)
    expect((status,len(body)),(200,5),'DB1 history reads synced copies and pending receipt')
    equal_copies()
    # The existing immediate completion transaction races with a midnight page.
    concurrent_id=int(sql(internal,"SELECT nextval(pg_get_serial_sequence('ledger','entry_id'))"))
    insert_entry(concurrent_id,'TX-SYNC-CONCURRENT',600)
    _,entries,_=core_get(f'/entries?after={concurrent_id-1}&upper={concurrent_id}&size=2')
    posting=dict(requestNo='RQ-SYNC-CONCURRENT',depositReference=None,primary=entries[0],recipient=None)
    sql(external,f"INSERT INTO transfer(request_no,account_id,request_type,amount,status,created_at) VALUES('RQ-SYNC-CONCURRENT',{populated},'\uC785\uAE08',600,'\uCC98\uB9AC\uC911',CURRENT_TIMESTAMP)")
    with ThreadPoolExecutor(max_workers=2) as pool:
        scan=pool.submit(run)
        completion=pool.submit(http,edge,'POST','/api/customer/transfers/test/copy-posting',posting,customer)
        expect(completion.result(timeout=20)[0],200,'immediate completion concurrent with sync')
        expect(scan.result(timeout=30)['success'],True,'concurrent scan success')
    expect(sql(external,f'SELECT count(*) FROM ledger WHERE entry_id={concurrent_id}'),'1','one copy under race')
    expect(sql(external,"SELECT result_tx_no FROM transfer WHERE request_no='RQ-SYNC-CONCURRENT'"),'TX-SYNC-CONCURRENT','immediate transaction completes receipt')
    expect(run()['inserted'],0,'concurrent writes remain idempotent')
    equal_copies()
    stop_core()
    expect(run(False)['errors'],1,'server2 outage')
    stop_core=start_core(core,core_properties)
    expect(run()['inserted'],0,'server2 restart recovery')
    # Ledger conflicts are detected without rewriting the pre-existing copy.
    conflict=int(sql(internal,"SELECT nextval(pg_get_serial_sequence('ledger','entry_id'))"))
    insert_entry(conflict,'TX-SYNC-CONFLICT',700)
    statement=sql(internal,f"SELECT format('INSERT INTO ledger(entry_id,tx_no,account_id,entry_type,amount,balance_after,occurred_at) VALUES (%s,%L,%s,%L,%s,%s,%L)',entry_id,tx_no,account_id,entry_type,amount,balance_after+1,created_at) FROM ledger WHERE entry_id={conflict}")
    sql(external,statement)
    result=run(False)
    expect((result['mismatches'],result['success']),(1,False),'ledger mismatch fails scan')
    expect(sql(external,f'SELECT balance_after FROM ledger WHERE entry_id={conflict}'),'701','mismatched ledger remains untouched')
    stop_edge();stop_core()
    return checks
