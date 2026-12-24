"""Real disposable PostgreSQL/Redis + production JWT/X.509/LedgerClient authentication path.
Only FDS and deposit authorization are explicit test fixtures; passwords are real BCrypt.
"""
from concurrent.futures import ThreadPoolExecutor
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
import os
from pathlib import Path
import ssl
import threading
import time

from mtls_read import make_certs, bundle, core_request


def exercise_account_auth(directory, sql, free_port, start_core, start_edge, http, customer, redis, staff=None,
                          flutter_probe=False, other=None):
    here = Path(__file__).resolve().parent
    root = here.parents[3]
    internal, external = 'fink_account_auth_core', 'fink_account_auth_edge'
    sql('postgres', f'CREATE DATABASE {internal}; CREATE DATABASE {external};')
    sql(internal, (root/'internal-server/src/test/resources/ledger-test-schema.sql').read_text('utf8'))
    sql(internal, (root/'internal-server/src/test/resources/ledger-request-link-proposal.sql').read_text('utf8'))
    sql(internal, "CREATE TABLE test_deposit_approval(reference varchar(100),member_id bigint,account_id bigint,amount numeric(18,0)); INSERT INTO test_deposit_approval VALUES('AUTH-TEST-APPROVAL',7,1,300); GRANT SELECT ON test_deposit_approval TO fink_ledger_app;")
    # Fixed, test-only approval originals; no HTTP approval-issuing endpoint.
    if os.environ.get('FINK_FRONT03C_SCREENS') == '1':
        sql(internal,"INSERT INTO test_deposit_approval VALUES('AUTH-DEPOSIT-COPY',7,1,300),('AUTH-DEPOSIT-LOSS',7,1,300),('AUTH-DEPOSIT-REUSE',7,1,300),('AUTH-DEPOSIT-OTHER-MEMBER',8,1,300),('AUTH-DEPOSIT-OTHER-ACCOUNT',7,2,300)")
    sql(external, (root/'external-server/src/test/resources/transfer-local-schema.sql').read_text('utf8'))
    seed = sql(internal, "SELECT string_agg(format('INSERT INTO account(account_id,account_no,member_id,created_at) VALUES(%s,%L,%s,%L);',account_id,account_no,member_id,created_at),'') FROM account")
    sql(external, seed)
    certs = directory/'account-auth-certs'
    make_certs(certs)
    core, edge = free_port(), free_port()
    start_core(core, internal, ('--server.ssl.bundle=server2', '--server.ssl.client-auth=need', *bundle(certs,'server2','core')))
    edge_settings = (f'--internal.url=https://localhost:{core}', '--fink.ledger.client.enabled=true', *bundle(certs,'internal','edge'))
    start_edge(edge, external, edge_settings)
    if flutter_probe:
        from flutter_auth_check import exercise_flutter_auth
        return exercise_flutter_auth(root,directory,edge,customer,other,redis,sql,internal,external)
    checks = 0
    def expect(actual, expected, label):
        nonlocal checks
        if actual != expected: raise AssertionError(f'{label}: expected {expected!r}, got {actual!r}')
        checks += 1
        if checks % 15 == 0: print(f'Account auth assertions checked: {checks}',flush=True)
    path = '/api/customer/transfers'
    def original(number, **extra):
        return dict(requestNo=number,accountId=1,requestType='출금',amount=2,**extra)
    def post(number, password='1234', port=edge, **extra):
        return http(port,'POST',path,{**original(number),**extra,'accountPassword':password},customer)
    def status(number):
        return sql(external,f"SELECT t.status||'|'||i.dispatch_stage||'|'||i.attempts||'|'||(t.processed_at IS NULL)||'|'||(i.rejection IS NULL) FROM transfer t JOIN transfer_intent i USING(request_no) WHERE request_no='{number}'")
    def count(number):
        return sql(internal,f"SELECT count(*) FROM ledger_request_link WHERE request_no='{number}'")
    failures='fink:ledger:account-auth:{7:1}:failures'
    verifying='fink:ledger:account-auth:{7:1}:verifying'
    def clear(): redis.client.delete(failures,verifying)
    clear()
    expect(http(edge,'POST',path,{**original('RQ-AUTH-NO-JWT'),'accountPassword':'1234'})[0],403,'missing JWT POST blocked by existing CSRF policy')
    expect(http(edge,'GET',path+'/RQ-AUTH-NO-JWT')[0],401,'missing JWT GET blocked by authentication')
    expect(http(edge,'POST',path,{**original('RQ-AUTH-BAD-JWT'),'accountPassword':'1234'},{'Authorization':'Bearer forged'})[0],401,'JWT forged')
    if staff is not None:
        expect(http(edge,'POST',path,{**original('RQ-AUTH-STAFF'),'accountPassword':'1234'},staff)[0],403,'staff cannot submit customer transaction')
        expect(sql(external,"SELECT count(*) FROM transfer WHERE request_no='RQ-AUTH-STAFF'"),'0','staff created no receipt')
    for password in (None,'','123','12345','abcd','RAW_AUTH_SECRET_DO_NOT_LOG'):
        number='RQ-AUTH-FORM-'+str(checks)
        code,body=post(number,password)
        expect((code,body.get('code')),(400,'ACCOUNT_PASSWORD_REQUIRED'),'missing/malformed password')
        expect(status(number),'처리중|NOT_SENT|1|true|true','format does not claim dispatch')
        expect(count(number),'0','format has no ledger link')
    before_wrong=sql(internal,'SELECT count(*) FROM ledger')
    expect(post('RQ-AUTH-RETYPE','9999')[0],403,'wrong password')
    expect(sql(internal,'SELECT count(*) FROM ledger'),before_wrong,'wrong password changes no ledger rows')
    expect(status('RQ-AUTH-RETYPE'),'처리중|NOT_SENT|2|true|true','auth failure releases only owned generation')
    expect(count('RQ-AUTH-RETYPE'),'0','wrong password has no financial effect')
    expect(redis.client.get(failures),'1','separate failure counter survives rollback')
    code,body=post('RQ-AUTH-RETYPE')
    expect((code,body.get('status')),(200,'완료'),'same original and new password succeeds')
    expect(any(field in json.dumps(body) for field in ('accountPassword','passwordHash','password_hash')),False,'customer response excludes credentials')
    posting=core_request(certs,core,'/internal/ledger/accounts/1/requests/RQ-AUTH-RETYPE/posting',member='7')
    expect(any(field in json.dumps(posting[1]) for field in ('accountPassword','passwordHash','password_hash')),False,'internal posting response excludes credentials')
    expect(redis.client.exists(failures),0,'success clears consecutive failures')
    expect(count('RQ-AUTH-RETYPE'),'1','one original one ledger')
    expect(post('RQ-AUTH-RETYPE',None)[1].get('resultTxNo'),body.get('resultTxNo'),'completed replay needs no password')
    changed=post('RQ-AUTH-RETYPE',amount=3)
    expect((changed[0],changed[1].get('code')),(409,'REQUEST_CONFLICT'),'original mismatch remains conflict')
    denied=post('RQ-AUTH-OTHER',accountId=2)
    expect((denied[0],denied[1].get('code')),(404,'RESOURCE_NOT_FOUND'),'other owner at edge')
    direct=core_request(certs,core,'/internal/ledger/transfers',member='8',body={**original('RQ-AUTH-CORE-OTHER'),'accountPassword':'1234'})
    expect(direct[0],404,'direct mTLS caller still needs ownership')
    for password,code in ((None,400),('9999',403),('bad',400)):
        number='RQ-AUTH-DIRECT-'+str(checks)
        response=core_request(certs,core,'/internal/ledger/transfers',member='7',body={**original(number),'accountPassword':password})
        expect(response[0],code,'direct core authentication cannot be bypassed')
        expect(count(number),'0','direct failed auth no link')
    clear()
    for index in range(5):
        code,body=post('RQ-AUTH-LOCK','9999')
        expect(code,423 if index==4 else 403,'fifth consecutive failure locks')
    expect(redis.client.get(failures),'5','five failures')
    expect(1_790_000 < redis.client.pttl(failures) <= 1_800_000,True,'configured 30 minute lock')
    expect(post('RQ-AUTH-LOCK')[0],423,'correct password cannot bypass lock')
    separate={**original('RQ-AUTH-SEPARATE'),'accountId':2,'accountPassword':'9999'}
    expect(core_request(certs,core,'/internal/ledger/transfers',member='8',body=separate)[0],403,'separate member/account authentication')
    expect(redis.client.get('fink:ledger:account-auth:{8:2}:failures'),'1','separate counter')
    separate['accountPassword']='1234'
    expect(core_request(certs,core,'/internal/ledger/transfers',member='8',body=separate)[1].get('code'),'INSUFFICIENT_FUNDS','valid authentication still enforces funds')
    expect(redis.client.exists('fink:ledger:account-auth:{8:2}:failures'),0,'successful auth reset survives financial rollback')
    expect(redis.client.get(failures),'5','other account success cannot reset locked account')
    # Controlled expiry rather than claiming to have waited thirty minutes.
    redis.client.pexpire(failures,1)
    time.sleep(.02)
    expect(post('RQ-AUTH-LOCK')[0],200,'expiry permits same original reentry')
    clear()
    before_parallel=sql(internal,'SELECT count(*) FROM ledger')
    with ThreadPoolExecutor(max_workers=12) as pool:
        replies=list(pool.map(lambda i: post('RQ-AUTH-CONCURRENT-'+str(i),'9999')[0],range(18)))
    expect(all(code in (403,423,409) for code in replies),True,'parallel failures fail closed')
    expect(redis.client.get(failures),'5','parallel failures cannot exceed the crypto budget')
    expect(sql(internal,"SELECT count(*) FROM ledger_request_link WHERE request_no LIKE 'RQ-AUTH-CONCURRENT-%'"),'0','parallel failed auth no ledger')
    expect(sql(internal,'SELECT count(*) FROM ledger'),before_parallel,'parallel failures leave ledger unchanged')
    clear()
    # An expired verifier token is not permission to mutate the next verifier's state.
    redis.client.set(verifying,'other-live-verifier',px=30000)
    expect(post('RQ-AUTH-BUSY')[1].get('code'),'ACCOUNT_AUTH_BUSY','bounded concurrency wait')
    expect(redis.client.get(verifying),'other-live-verifier','foreign verifier lease untouched')
    clear()
    with ThreadPoolExecutor(max_workers=8) as pool:
        replies=list(pool.map(lambda _: post('RQ-AUTH-DUP'),range(12)))
    expect(any(code==200 for code,_ in replies),True,'parallel identical request completed')
    expect(count('RQ-AUTH-DUP'),'1','parallel identical request one ledger link')
    expect(sql(internal,"SELECT count(*) FROM ledger l JOIN ledger_request_link r ON r.tx_no=l.tx_no WHERE r.request_no='RQ-AUTH-DUP'"),'1','parallel one debit')
    # Authentication for deposit and paired transfer uses the same DB2 verifier.
    expect(post('RQ-AUTH-DEPOSIT',requestType='입금',amount=300,depositReference='AUTH-TEST-APPROVAL')[0],200,'deposit password + approved test fixture')
    expect(post('RQ-AUTH-TRANSFER',requestType='이체',toAccountNo='110-2000')[0],200,'paired transfer password')
    expect(sql(internal,"SELECT count(*) FROM ledger WHERE tx_no IN (SELECT tx_no FROM ledger_request_link WHERE request_no='RQ-AUTH-TRANSFER' UNION SELECT recipient_tx_no FROM ledger_request_link WHERE request_no='RQ-AUTH-TRANSFER')"),'2','paired transfer atomic entries')
    pending_edge=free_port()
    start_edge(pending_edge,external,(*edge_settings,'--fink.local.auth.fds-pending=true'))
    transfer = dict(requestType='이체',toAccountNo='110-2000')
    expect(post('RQ-AUTH-FDS',port=pending_edge,**transfer)[1].get('code'),'FDS_PENDING','mock FDS pending')
    expect(post('RQ-AUTH-FDS',None,**transfer)[1].get('code'),'ACCOUNT_PASSWORD_REQUIRED','NOT_SENT FDS reentry needs fresh password')
    expect(status('RQ-AUTH-FDS'),'처리중|NOT_SENT|1|true|true','FDS hold no dispatch')
    expect(post('RQ-AUTH-FDS',**transfer)[0],200,'same FDS original resumes with password and explicit approved fixture')
    # DB2 committed + DB1 copy failed. Recovery must not need the old or current password.
    sql(external,"CREATE FUNCTION auth_copy_fail() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN RAISE EXCEPTION 'isolated copy failure'; END; $$; CREATE TRIGGER auth_copy_fail BEFORE INSERT ON ledger FOR EACH ROW EXECUTE FUNCTION auth_copy_fail();")
    expect(post('RQ-AUTH-COPY')[1].get('code'),'RESULT_UNCONFIRMED','copy failure is unconfirmed')
    expect(count('RQ-AUTH-COPY'),'1','core committed once despite copy failure')
    sql(external,'DROP TRIGGER auth_copy_fail ON ledger; DROP FUNCTION auth_copy_fail();')
    sql(internal,"UPDATE account SET password_hash=crypt('5678',gen_salt('bf',10)) WHERE account_id=1")
    expect(post('RQ-AUTH-COPY',None)[1].get('status'),'완료','confirmed posting repaired without password after test-only hash change')
    expect(count('RQ-AUTH-COPY'),'1','copy recovery never posts another debit')
    sql(internal,"UPDATE account SET password_hash=crypt('1234',gen_salt('bf',10)) WHERE account_id=1")
    # Real TLS fault proxy: consume the upstream response, then lose or delay only that reply.
    waiting, release = threading.Event(), threading.Event()
    forwarded = []
    class Fault(BaseHTTPRequestHandler):
        def forward(self, data=None):
            code,body,_=core_request(certs,core,self.path,member=self.headers.get('X-Fink-Member'),body=data)
            if data is not None:
                forwarded.append(data['requestNo'])
                if data['requestNo'] in ('RQ-AUTH-LOST','RQ-AUTH-LOST-DENY'):
                    self.close_connection=True
                    return
                if data['requestNo']=='RQ-AUTH-STALE':
                    waiting.set()
                    release.wait(4)
            payload=json.dumps(body).encode()
            self.send_response(code); self.send_header('Content-Type','application/json')
            self.send_header('Content-Length',str(len(payload))); self.end_headers(); self.wfile.write(payload)
        def do_GET(self): self.forward()
        def do_POST(self):
            if self.headers.get('Transfer-Encoding','').lower()=='chunked':
                chunks=[]
                while True:
                    length=int(self.rfile.readline().split(b';')[0],16)
                    if not length: self.rfile.readline(); break
                    chunks.append(self.rfile.read(length)); self.rfile.read(2)
                data=b''.join(chunks)
            else: data=self.rfile.read(int(self.headers['Content-Length']))
            self.forward(json.loads(data))
        def log_message(self,*args): pass
    proxy=ThreadingHTTPServer(('127.0.0.1',0),Fault)
    tls=ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    tls.load_cert_chain(certs/'core.crt',certs/'core.key')
    tls.load_verify_locations(certs/'test-ca.crt'); tls.verify_mode=ssl.CERT_REQUIRED
    proxy.socket=tls.wrap_socket(proxy.socket,server_side=True)
    threading.Thread(target=proxy.serve_forever,daemon=True).start()
    faulty_edge=free_port()
    faulty_settings=(f'--internal.url=https://localhost:{proxy.server_port}', '--fink.ledger.client.enabled=true', *bundle(certs,'internal','edge'))
    start_edge(faulty_edge,external,faulty_settings)
    try:
        expect(post('RQ-AUTH-LOST',port=faulty_edge)[1].get('code'),'RESULT_UNCONFIRMED','lost financial response remains uncertain')
        expect(status('RQ-AUTH-LOST'),'처리중|POSSIBLY_SENT|1|true|true','loss must not reset dispatch')
        expect(post('RQ-AUTH-LOST',None)[1].get('status'),'완료','lost response recovery reads confirmed posting without password')
        expect(count('RQ-AUTH-LOST'),'1','lost response never duplicates ledger')
        expect(forwarded.count('RQ-AUTH-LOST'),1,'no recovery POST to core')
        expect(post('RQ-AUTH-LOST-DENY','9999',port=faulty_edge)[1].get('code'),'RESULT_UNCONFIRMED','lost authentication failure is not assumed safe')
        expect(status('RQ-AUTH-LOST-DENY'),'처리중|POSSIBLY_SENT|1|true|true','lost denial stays POSSIBLY_SENT')
        expect(post('RQ-AUTH-LOST-DENY',None)[1].get('code'),'RESULT_UNCONFIRMED','negative lookup cannot authorize a new POST')
        expect(count('RQ-AUTH-LOST-DENY'),'0','lost denial did not post new financial transaction')
        # Simulate another dispatch generation while an old auth failure response is delayed.
        # This adversarial state injection occurs only in the owned test DB, never in production.
        with ThreadPoolExecutor(max_workers=1) as pool:
            old=pool.submit(lambda: post('RQ-AUTH-STALE','9999',port=faulty_edge))
            if not waiting.wait(3): raise AssertionError('auth failure pause was not reached')
            sql(external,"UPDATE transfer_intent SET dispatch_stage='NOT_SENT',attempts=attempts+1 WHERE request_no='RQ-AUTH-STALE' AND dispatch_stage='POSSIBLY_SENT'")
            expect(post('RQ-AUTH-STALE')[0],200,'new dispatch generation completes')
            release.set()
            expect(old.result(timeout=8)[1].get('code'),'RESULT_UNCONFIRMED','old failure cannot reset a newer generation')
        expect(status('RQ-AUTH-STALE'),'완료|POSSIBLY_SENT|2|false|true','old failure preserved committed state')
        expect(count('RQ-AUTH-STALE'),'1','fenced concurrent generation one ledger')
    finally:
        release.set(); proxy.shutdown(); proxy.server_close()
    sql(external,'REVOKE UPDATE(attempts) ON transfer_intent FROM fink_transfer_app')
    try:
        expect(post('RQ-AUTH-RELEASE-DOWN','9999')[1].get('code'),'RESULT_UNCONFIRMED','DB1 release permission failure is unconfirmed')
        expect(status('RQ-AUTH-RELEASE-DOWN'),'처리중|POSSIBLY_SENT|1|true|true','failed release never assumes NOT_SENT')
        expect(count('RQ-AUTH-RELEASE-DOWN'),'0','failed release no financial mutation')
    finally:
        sql(external,'GRANT UPDATE(attempts) ON transfer_intent TO fink_transfer_app')
    expect(post('RQ-AUTH-RELEASE-DOWN')[1].get('code'),'RESULT_UNCONFIRMED','permission restoration cannot silently authorize a new POST')
    # Redis responds with an explicit storage permission error before any financial write.
    redis.client.execute_command('ACL','SETUSER','default','-eval','-evalsha')
    try:
        denied_store=post('RQ-AUTH-STORE-DENIED')
        expect((denied_store[0],denied_store[1].get('code')),(503,'ACCOUNT_AUTH_UNAVAILABLE'),'explicit Redis permission failure fails closed')
        expect(status('RQ-AUTH-STORE-DENIED'),'처리중|NOT_SENT|2|true|true','explicit storage failure releases owned generation')
        expect(count('RQ-AUTH-STORE-DENIED'),'0','storage permission failure no financial effect')
    finally:
        redis.client.execute_command('ACL','SETUSER','default','+eval','+evalsha')
    expect(post('RQ-AUTH-STORE-DENIED')[0],200,'known unexecuted original resumes after storage permission restoration')
    # Examine all columns, not just DTO fields: no password added to either receipt table.
    for db,tables in ((external,"'transfer','transfer_intent','ledger','account'"),(internal,"'ledger_request_link','ledger'")):
        expect(sql(db,f"SELECT count(*) FROM information_schema.columns WHERE table_schema='public' AND table_name IN ({tables}) AND column_name ILIKE '%password%'"),'0','no credentials in financial persistence')
    expect(redis.client.llen('ai:jobs:fds:ready'),0,'test approval never generates a real FDS approval')
    # Real Redis outage: the authenticated original must stay resumable without financial mutation.
    redis.stop()
    down=post('RQ-AUTH-STORE-DOWN')
    expect((down[0],down[1].get('code')),(503,'RESULT_UNCONFIRMED'),'Redis reconnection outlives mTLS response deadline; outcome remains uncertain')
    expect(status('RQ-AUTH-STORE-DOWN'),'처리중|POSSIBLY_SENT|1|true|true','unreceived storage failure response must not reset dispatch')
    expect(count('RQ-AUTH-STORE-DOWN'),'0','authentication store outage no ledger')
    for cert in ('wrong-name',):
        expect(core_request(certs,core,'/internal/ledger/transfers',member='7',cert=cert,body={**original('RQ-AUTH-WRONG-SERVER'),'accountPassword':'1234'})[0],403,'wrong server identity blocked')
    for cert in (None,'wrong-ca'):
        try: core_request(certs,core,'/internal/ledger/transfers',member='7',cert=cert,body=original('RQ-AUTH-NO-CERT'))
        except (OSError,ssl.SSLError): checks += 1
        else: raise AssertionError('untrusted certificate reached HTTP')
    hash_value=sql(internal,'SELECT password_hash FROM account WHERE account_id=1')
    for db in (internal,external):
        for log in directory.glob(db+'-*.log'):
            text=log.read_text('utf8',errors='replace')
            expect(any(secret in text for secret in (hash_value,'RAW_AUTH_SECRET_DO_NOT_LOG','accountPassword=1234','"accountPassword":"1234"')),False,'credentials absent from application logs')
    print(f'Account authentication real PostgreSQL/Redis/mTLS assertions passed: {checks}; FDS/deposit approval fixtures only',flush=True)
    return checks
