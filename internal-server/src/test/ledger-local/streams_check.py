"""Disposable PostgreSQL/Redis transport regression. No production endpoints or approval issuer."""
from contextlib import ExitStack
from pathlib import Path
import base64, json, os, secrets, socket, ssl, subprocess, tempfile, threading, time, uuid
from http.client import HTTPSConnection, RemoteDisconnected
from http.server import ThreadingHTTPServer
from xml.etree import ElementTree
from run import ROOT, HERE, PG, INTERNAL, EXTERNAL, LossProxy, free_port, http, jwt
from redis_fixture import isolated_redis
from urllib.parse import urlsplit
from concurrent.futures import ThreadPoolExecutor


def run_streams(transfer_preflight=False):
    with tempfile.TemporaryDirectory(prefix='fink-streams-') as directory, ExitStack() as stack:
        folder = Path(directory)
        redis = stack.enter_context(isolated_redis())
        password, app_password = secrets.token_urlsafe(32), secrets.token_urlsafe(32)
        env = dict(os.environ, PGPASSWORD=password, PGCLIENTENCODING='UTF8')
        port, edge, core_port = free_port(), free_port(), free_port()
        certs = folder/'certs'
        subprocess.run(['powershell.exe','-NoProfile','-ExecutionPolicy','RemoteSigned',
            '-File',str(ROOT/'scripts/make-dev-certs.ps1'),'-CertDir',str(certs),'-Days','1'],
            check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=45)
        def bundle(name, cert):
            prefix = f'--spring.ssl.bundle.pem.{name}'
            return tuple(f'{prefix}.{key}={(certs/file).as_uri()}' for key, file in (
                ('keystore.certificate', cert+'.crt'), ('keystore.private-key', cert+'.key'),
                ('truststore.certificate', 'ca.crt')))
        cluster = folder/'pgdata'
        pwfile = folder/'password'
        pwfile.write_text(password, encoding='ascii')
        def pg(name, *args):
            with (folder/'postgres-commands.log').open('ab') as log:
                subprocess.run([str(PG/(name+'.exe')), *map(str,args)], env=env, check=True,
                    stdout=log, stderr=log, timeout=90)
        pg('initdb','-D',cluster,'-U','fink_test_admin','-A','scram-sha-256',
           '--encoding=UTF8','--locale=C','--pwfile',pwfile)
        pwfile.unlink()
        pg('pg_ctl','-D',cluster,'-l',folder/'postgres.log','-o',f'-h 127.0.0.1 -p {port}','-w','start')
        stack.callback(pg,'pg_ctl','-D',cluster,'-m','fast','-w','stop')
        def sql(db, text):
            r=subprocess.run([str(PG/'psql.exe'),'-X','-qAt','-w','-v','ON_ERROR_STOP=1',
                '-h','127.0.0.1','-p',str(port),'-U','fink_test_admin','-d',db],
                input=text, env=env, capture_output=True, encoding='utf8')
            if r.returncode:
                raise RuntimeError(r.stderr.replace(password,'***').replace(app_password,'***')[-1000:])
            return r.stdout.strip()
        assert Path(sql('postgres','SHOW data_directory')).resolve()==cluster.resolve()
        sql('postgres',f"CREATE ROLE fink_ledger_app LOGIN PASSWORD '{app_password}'; CREATE ROLE fink_transfer_app LOGIN PASSWORD '{app_password}'; CREATE DATABASE {INTERNAL}; CREATE DATABASE {EXTERNAL}; CREATE DATABASE review_test;")
        fixture_id=str(uuid.uuid4())
        sql(INTERNAL,f"CREATE TABLE fink_fixture_owner(run_id uuid PRIMARY KEY); INSERT INTO fink_fixture_owner VALUES('{fixture_id}');")
        env.update(FINK_LEDGER_TEST_PG_PORT=str(port), FINK_LEDGER_TEST_ADMIN_PASSWORD=password,
            FINK_LEDGER_TEST_APP_PASSWORD=app_password,FINK_LEDGER_FIXTURE_ID=fixture_id,
            FINK_AUTH_TEST_REDIS_PORT=str(redis.port), FINK_AUTH_TEST_REDIS_PASSWORD=urlsplit(redis.url).password,
            REVIEW_TEST_PORT=str(port), REVIEW_TEST_USER='fink_test_admin', REVIEW_TEST_PASSWORD=password)
        def build(module):
            cp=folder/(module+'.classpath')
            build_env=dict(env,FINK_LOCAL_CLASSPATH=str(cp))
            tasks=['testClasses','ledgerLocalClasspath'] if env.get('FINK_STREAMS_REUSE_TESTS')=='1' else ['test','--rerun-tasks','ledgerLocalClasspath']
            result=subprocess.run([str(ROOT/module/'gradlew.bat'),'-p',str(ROOT/module),'--no-daemon','--console=plain',
                '-I',str(HERE/'classpath.gradle'),*tasks],
                env=build_env,capture_output=True)
            if result.returncode:
                print(result.stdout.decode('utf8',errors='replace')[-3500:],flush=True)
                raise RuntimeError(module+' isolated JUnit failed')
            totals={k:0 for k in ('tests','failures','errors','skipped')}
            for file in (ROOT/module/'build/test-results/test').glob('TEST-*.xml'):
                suite=ElementTree.parse(file).getroot()
                for k in totals: totals[k]+=int(suite.get(k,0))
            print(module+(' prior isolated JUnit results reused; fixtures compiled ' if env.get('FINK_STREAMS_REUSE_TESTS')=='1' else ' isolated JUnit ')+str(totals),flush=True)
            assert totals['tests'] and not any(totals[k] for k in ('failures','errors','skipped'))
            return cp.read_text('utf8').strip()
        core_cp=build('internal-server')
        edge_cp=build('external-server')
        sql(INTERNAL,(ROOT/'internal-server/src/test/resources/ledger-test-schema.sql').read_text('utf8'))
        sql(INTERNAL,(ROOT/'internal-server/src/test/resources/ledger-request-link-proposal.sql').read_text('utf8'))
        sql(INTERNAL,"CREATE TABLE test_deposit_approval(reference text,member_id bigint,account_id bigint,amount numeric(18,0)); INSERT INTO test_deposit_approval VALUES('APPROVAL-STREAMS',7,1,300); GRANT SELECT ON test_deposit_approval TO fink_ledger_app;")
        sql(EXTERNAL,(ROOT/'external-server/src/test/resources/transfer-local-schema.sql').read_text('utf8'))
        sql(EXTERNAL,sql(INTERNAL,"SELECT string_agg(format('INSERT INTO account(account_id,account_no,member_id,created_at) VALUES(%s,%L,%s,%L);',account_id,account_no,member_id,created_at),'') FROM account"))
        key=secrets.token_bytes(32)
        payload_key=base64.b64encode(secrets.token_bytes(32)).decode()
        def start(cp, main, db, extra=()):
            log=stack.enter_context((folder/(main+'.log')).open('wb'))
            args=folder/(main+'.args')
            args.write_text('-cp\n"'+cp.replace('\\','/')+'"\n'+main,encoding='mbcs')
            process_env={k:v for k,v in os.environ.items() if not k.startswith(('FINK_','SPRING_','PG','JWT_','SMS_'))}
            process_env.update(SPRING_DATASOURCE_PASSWORD=app_password, FINK_LEDGER_PAYLOAD_KEY=payload_key,
                JWT_SECRET=__import__('base64').b64encode(key).decode(),JWT_ACCESS_TOKEN_TIME='15m')
            cmd=[str(Path(env['JAVA_HOME'])/'bin/java.exe'),'-Dfile.encoding=UTF-8','@'+str(args),
                '--spring.config.location=optional:classpath:/ledger-local-empty.properties',
                '--spring.sql.init.mode=never','--spring.jpa.hibernate.ddl-auto=none','--spring.jpa.open-in-view=false',
                f'--spring.datasource.url=jdbc:postgresql://127.0.0.1:{port}/{db}',
                '--spring.datasource.username='+('fink_ledger_app' if db==INTERNAL else 'fink_transfer_app'),
                '--spring.data.redis.host=127.0.0.1',f'--spring.data.redis.port={redis.port}',
                '--spring.data.redis.password='+urlsplit(redis.url).password,'--spring.data.redis.timeout=10s',
                '--fink.ledger.payload-key=${FINK_LEDGER_PAYLOAD_KEY}',*extra]
            proc=subprocess.Popen(cmd,env=process_env,cwd=folder,stdout=log,stderr=subprocess.STDOUT,
                creationflags=subprocess.CREATE_NO_WINDOW)
            def stop():
                if proc.poll() is None: proc.terminate();proc.wait(timeout=20)
            stack.callback(stop)
            return proc
        core_args=('--server.address=127.0.0.1',f'--server.port={core_port}',
                   '--server.ssl.bundle=server2','--server.ssl.client-auth=need',*bundle('server2','server2'),
                   '--fink.ledger.store.enabled=true','--fink.ledger.write.enabled=true',
                   '--fink.ledger.account-auth.enabled=true','--fink.ledger.transfer-mtls.enabled=true')
        core=start(core_cp,'internal.ledger.LocalStreamsLedgerServer',INTERNAL,core_args)
        for _ in range(600):
            if core.poll() is not None:
                print((folder/'internal.ledger.LocalStreamsLedgerServer.log').read_text('utf8',errors='replace')[-3500:],flush=True)
            assert core.poll() is None,'Streams core stopped before readiness'
            if redis.client.exists('stream:ledger'):break
            time.sleep(.1)
        if not redis.client.exists('stream:ledger'):
            details=(folder/'internal.ledger.LocalStreamsLedgerServer.log').read_text('utf8',errors='replace')[-3500:]
            for secret in (password, app_password, urlsplit(redis.url).password, payload_key):
                details=details.replace(secret,'***')
            print(details,flush=True)
            raise AssertionError('Worker did not create group')
        edge_process=start(edge_cp,'external.transfer.LocalStreamsTransferServer',EXTERNAL,
            ('--server.address=127.0.0.1',f'--server.port={edge}',
             f'--internal.url=https://localhost:{core_port}',*bundle('internal','server1'),
             '--fink.ledger.transfer-mtls.enabled=true',
             '--fink.ledger.copy-sync.enabled=true','--fink.ledger.copy-sync.page-size=2'))
        for _ in range(600):
            if edge_process.poll() is not None:
                print((folder/'external.transfer.LocalStreamsTransferServer.log').read_text('utf8',errors='replace')[-3500:],flush=True)
            assert edge_process.poll() is None,'Streams edge stopped before readiness'
            try:
                with socket.create_connection(('127.0.0.1',edge),timeout=.1):break
            except OSError:time.sleep(.1)
        headers={'Authorization':'Bearer '+jwt(key,7)}
        path='/api/customer/transfers'
        checks=0
        def expect(actual,expected,label):
            nonlocal checks
            if actual != expected:
                for main in ('internal.ledger.LocalStreamsLedgerServer','external.transfer.LocalStreamsTransferServer'):
                    details=(folder/(main+'.log')).read_text('utf8',errors='replace')[-5000:]
                    for secret in (password, app_password, urlsplit(redis.url).password, payload_key):
                        details=details.replace(secret,'***')
                    print(main+'\n'+details,flush=True)
                raise AssertionError(f'{label}: expected {expected!r}, got {actual!r}')
            checks+=1
        def post(no,kind='출금',amount=10,**extra):
            return http(edge,'POST',path,dict(requestNo=no,accountId=1,requestType=kind,amount=amount,accountPassword='1234',**extra),headers)
        expect(http(edge,'GET','/api/customer/accounts',headers=headers)[1][0]['frozen'],False,'frozen contract')
        cash_deposit=post('ST-DEPOSIT','입금',300,depositReference='APPROVAL-STREAMS')
        expect((cash_deposit[0],cash_deposit[1].get('code')),(200,None),'approved fixture deposit')
        expect(post('ST-WITHDRAW')[0],200,'withdrawal')
        original=dict(requestNo='ST-TRANSFER',accountId=1,requestType='이체',amount=20,toAccountNo='110-2000')
        def preflight(body, auth=headers):
            return http(edge,'POST',path+'/preflight',body,auth)
        def pair_count(no):
            return sql(INTERNAL, "SELECT count(*) FROM ledger l JOIN ledger_request_link r "
                       f"ON l.tx_no IN (r.tx_no,r.recipient_tx_no) WHERE r.request_no='{no}'")
        foreign={'Authorization':'Bearer '+jwt(key,8)}
        expect(preflight(original,foreign)[0],404,'foreign source denied')
        expect(preflight(dict(original,accountPassword='1234'))[0],400,'preflight refuses password')
        expect(preflight(original)[1]['code'],'FDS_PENDING','queued preflight')
        expect(pair_count('ST-TRANSFER'),'0','preflight never records a ledger row')
        expect(preflight(dict(original,amount=21))[1]['code'],'REQUEST_CONFLICT','immutable original')
        expect(preflight(original),(200,{'requestNo':'ST-TRANSFER','ready':True}),'ready without password')
        expect(pair_count('ST-TRANSFER'),'0','ready alone never executes')
        def paired_totals():
            totals=sql(INTERNAL,"SELECT count(*) FILTER (WHERE entry_type='이체출금'), "
                       "count(*) FILTER (WHERE entry_type='이체입금') FROM ledger")
            return tuple(int(total) for total in totals.split('|'))
        before=paired_totals()
        with ThreadPoolExecutor(max_workers=2) as pool:
            outcomes=list(pool.map(lambda _:http(edge,'POST',path,original,headers)[0],range(2)))
        expect(all(status in (200,503) for status in outcomes),True,'concurrent submit stays safe')
        expect(post('ST-TRANSFER','이체',20,toAccountNo='110-2000')[0],200,'idempotent replay')
        expect(pair_count('ST-TRANSFER'),'2','one sender debit and one recipient credit')
        expect(paired_totals(),tuple(total+1 for total in before),'no additional debit or credit')
        held=dict(original,requestNo='ST-FDS-HELD')
        expect(preflight(held)[1]['code'],'FDS_HELD','held preflight')
        expect(pair_count('ST-FDS-HELD'),'0','held transfer records nothing')
        expired=dict(original,requestNo='ST-FDS-EXPIRED')
        expect(http(edge,'POST',path,expired,headers)[1]['code'],'FDS_PENDING','expired at dispatch claim')
        expect(pair_count('ST-FDS-EXPIRED'),'0','expired approval records nothing')
        lost=dict(original,requestNo='ST-TRANSFER-LOST',amount=2)
        expect(preflight(lost)[0],200,'next transfer allowed after abandoned and held checks')
        sql(EXTERNAL,"CREATE FUNCTION transfer_copy_failure() RETURNS trigger LANGUAGE plpgsql AS $$ "
            "BEGIN RAISE EXCEPTION 'isolated copy failure'; END $$; CREATE TRIGGER transfer_copy_failure "
            "BEFORE INSERT ON ledger FOR EACH ROW EXECUTE FUNCTION transfer_copy_failure();")
        expect(http(edge,'POST',path,lost,headers)[1]['code'],'RESULT_UNCONFIRMED','committed with lost completion')
        expect(pair_count('ST-TRANSFER-LOST'),'2','one committed transfer pair before recovery')
        sql(EXTERNAL,'DROP TRIGGER transfer_copy_failure ON ledger; DROP FUNCTION transfer_copy_failure();')
        expect(http(edge,'GET',path+'/ST-TRANSFER-LOST',headers=headers)[1]['status'],'처리중','original receipt first')
        expect(http(edge,'POST',path,dict(lost,accountPassword=None),headers)[0],200,'same request recovered without password')
        expect(pair_count('ST-TRANSFER-LOST'),'2','recovery introduces no additional entry')
        dropped=dict(original,requestNo='RQ-LOST',amount=3)
        expect(preflight(dropped)[0],200,'preflight for dropped response')
        with ThreadingHTTPServer(('127.0.0.1',0),LossProxy) as proxy:
            proxy.core, proxy.posts, proxy.review_responses, proxy.dropped = edge, [], None, False
            thread=threading.Thread(target=proxy.serve_forever)
            thread.start()
            try:
                try:
                    http(proxy.server_port,'POST',path,dropped,{**headers,'X-Fink-Member':'7'})
                except RemoteDisconnected:
                    expect(proxy.dropped,True,'successful upstream response dropped')
                else:
                    raise AssertionError('fixture did not drop the response')
            finally:
                proxy.shutdown()
                thread.join()
        expect(http(edge,'GET',path+'/RQ-LOST',headers=headers)[1]['status'],'완료','same request lookup after response loss')
        expect(pair_count('RQ-LOST'),'2','dropped response creates only one transfer pair')
        tls=ssl.create_default_context(cafile=str(certs/'ca.crt'))
        connection=HTTPSConnection('localhost',core_port,context=tls,timeout=4)
        try:
            connection.request('POST','/internal/ledger/transfers',b'{}',{'Content-Type':'application/json'})
            expect(connection.getresponse().status,403,'transport without a client certificate denied')
        except (ssl.SSLError, ConnectionError):
            expect(True,True,'transport without a client certificate denied by TLS')
        finally:
            connection.close()
        if transfer_preflight:
            print(f'Internal transfer PostgreSQL/mTLS assertions passed: {checks}',flush=True)
            return
        # Duplicate delivery uses different queue IDs but the exact same financial original.
        for _ in range(2):
            message_id=str(uuid.uuid4())
            original=dict(requestNo='ST-WITHDRAW',accountId=1,requestType='출금',amount=10,accountPassword='1234')
            redis.client.xadd('stream:ledger',{'message':json.dumps(dict(id=message_id,type='SEND_MONEY',memberId=7,body=json.dumps(original),deadline=0))})
            reply=redis.client.brpop('reply:'+message_id,timeout=8)
            expect(json.loads(reply[1])['status'],200,'duplicate queue delivery returns original result')
        expect(sql(INTERNAL,"SELECT count(*) FROM ledger_request_link WHERE request_no='ST-WITHDRAW'"),'1','duplicate consumers no duplicate debit')
        with ThreadPoolExecutor(max_workers=2) as pool:
            outcomes=list(pool.map(lambda _:post('ST-PARALLEL')[0],range(2)))
        expect(all(status in (200,503) for status in outcomes),True,'concurrent requests stay completed or unconfirmed')
        expect(post('ST-PARALLEL')[0],200,'parallel request converges on original result')
        expect(sql(INTERNAL,"SELECT count(*) FROM ledger_request_link WHERE request_no='ST-PARALLEL'"),'1','concurrent request creates one debit')
        sql(INTERNAL,"INSERT INTO restriction(record_no,account_id,action,registered_by,approved_by,created_at) VALUES('ST-FREEZE',1,'동결','staff1','staff2',CURRENT_TIMESTAMP)")
        expect(http(edge,'GET','/api/customer/accounts',headers=headers)[1][0]['frozen'],True,'actual active freeze returned')
        expect(post('ST-FROZEN')[0],409,'active freeze blocks debit')
        sql(INTERNAL,"INSERT INTO restriction(record_no,account_id,action,releases_id,registered_by,approved_by,created_at) SELECT 'ST-RELEASE',1,'해제',restriction_id,'staff1','staff2',CURRENT_TIMESTAMP FROM restriction WHERE record_no='ST-FREEZE'")
        expect(http(edge,'GET','/api/customer/accounts',headers=headers)[1][0]['frozen'],False,'matching release clears freeze status')
        expect(post('ST-POOR',amount=999999)[0],409,'insufficient funds')
        expect(post('ST-SELF','이체',1,toAccountNo='110-1000')[0],400,'self transfer')
        expect(post('ST-MISSING','이체',1,toAccountNo='110-9999')[0],404,'missing recipient')
        bad=dict(requestNo='ST-AUTH',accountId=1,requestType='출금',amount=1,accountPassword='9999')
        expect(http(edge,'POST',path,bad,headers)[0],403,'bad password')
        expect(sql(INTERNAL,"SELECT count(*) FROM ledger_request_link WHERE request_no='ST-AUTH'"),'0','bad password no ledger')
        bad['accountPassword']='1234'
        expect(http(edge,'POST',path,bad,headers)[0],200,'same original password retry')
        expect(http(edge,'GET',path+'/accounts/2/balance',headers=headers)[0],404,'ownership')
        expect(http(edge,'GET',path+'/accounts/1/balance/copy',headers=headers)[1]['source'],'DB1_COPY','copy source')
        sql(INTERNAL,"INSERT INTO account(member_id,account_no,password_hash,created_at) VALUES(7,'110-4000',crypt('1234',gen_salt('bf',10)),CURRENT_TIMESTAMP)")
        accounts=http(edge,'GET','/api/customer/accounts',headers=headers)[1]
        expect([a['accountId'] for a in accounts],[1,4],'new original account visible before DB1 copy')
        expect(http(edge,'GET',path+'/accounts/4/balance',headers=headers)[1]['balanceAfter'],0,'new account original zero')
        expect(http(edge,'GET',path+'/accounts/4/balance/copy',headers=headers)[0],404,'missing copy is not zero')
        sync=http(edge,'GET',path+'/test/copy-sync',headers=headers)
        expect(sync[0],200,'paged original copy sync')
        expect(sync[1]['success'],True,'all copy batches validated')
        repeated=http(edge,'GET',path+'/test/copy-sync',headers=headers)[1]
        expect(repeated['inserted'],0,'repeated sync inserts no duplicates')
        sql(INTERNAL,"INSERT INTO test_deposit_approval VALUES('APPROVAL-NEW',7,4,100)")
        first=dict(requestNo='ST-FIRST',accountId=4,requestType='입금',amount=100,depositReference='APPROVAL-NEW',accountPassword='1234')
        expect(http(edge,'POST',path,first,headers)[0],200,'first deposit into new account')
        expect(http(edge,'GET',path+'/accounts/4/balance/copy',headers=headers)[1]['balanceAfter'],100,'first deposit copy balance')
        sql(EXTERNAL,"CREATE FUNCTION isolated_copy_failure() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN RAISE EXCEPTION 'isolated copy failure'; END $$; CREATE TRIGGER isolated_copy_failure BEFORE INSERT ON ledger FOR EACH ROW EXECUTE FUNCTION isolated_copy_failure();")
        expect(post('ST-COPY-FAIL')[0],503,'committed original with DB1 copy failure stays unconfirmed')
        sql(EXTERNAL,"DROP TRIGGER isolated_copy_failure ON ledger; DROP FUNCTION isolated_copy_failure();")
        recover=dict(requestNo='ST-COPY-FAIL',accountId=1,requestType='출금',amount=10)
        expect(http(edge,'POST',path,recover,headers)[0],200,'copy repair does not need password')
        expect(sql(INTERNAL,"SELECT count(*) FROM ledger_request_link WHERE request_no='ST-COPY-FAIL'"),'1','copy repair creates no new debit')
        # Stop before submitting: timeout leaves POSSIBLY_SENT, then a restarted Worker executes once.
        core.terminate();core.wait(timeout=20)
        orphan_id=str(uuid.uuid4())
        # A separate owned account keeps this lease-reclaim test independent of account-auth contention.
        orphan=dict(requestNo='ST-RECLAIM',accountId=2,requestType='출금',amount=1,accountPassword='1234')
        redis.client.xadd('stream:ledger',{'message':json.dumps(dict(id=orphan_id,type='SEND_MONEY',memberId=8,body=json.dumps(orphan),deadline=0))})
        redis.client.xreadgroup('ledger-workers','isolated-crashed-consumer',{'stream:ledger':'>'},count=1)
        expect(post('ST-DELAY')[0],503,'worker offline unconfirmed')
        expect(sql(EXTERNAL,"SELECT dispatch_stage FROM transfer_intent WHERE request_no='ST-DELAY'"),'POSSIBLY_SENT','never rewind delayed request')
        pending_messages=[json.loads(row['message']) for _,row in redis.client.xrange('stream:ledger')]
        expect(any('accountPassword' in json.loads(m['body']) for m in pending_messages),True,
               'security observation: pending stream contains plaintext credential')
        print('Security observation: pending credential remains in Redis until consumption; no value printed.',flush=True)
        print('Waiting for the actual 30-second Worker claim lease before restart',flush=True)
        time.sleep(31)
        core=start(core_cp,'internal.ledger.LocalStreamsLedgerServer',INTERNAL,core_args)
        for _ in range(250):
            if sql(INTERNAL,"SELECT count(*) FROM ledger_request_link WHERE request_no IN('ST-DELAY','ST-RECLAIM')")=='2':break
            time.sleep(.1)
        expect(http(edge,'POST',path,dict(requestNo='ST-DELAY',accountId=1,requestType='출금',amount=10),headers)[0],200,'password-free confirmed copy recovery')
        expect(sql(INTERNAL,"SELECT count(*) FROM ledger_request_link WHERE request_no='ST-DELAY'"),'1','one delayed ledger')
        expect(sql(INTERNAL,"SELECT count(*) FROM ledger_request_link WHERE request_no='ST-RECLAIM'"),'1','abandoned pending message reclaimed once')
        print(f'Real PostgreSQL/Redis Streams HTTP checks passed: {checks}',flush=True)
        print('Mock FDS and fixed deposit approval only; no operational authorization.',flush=True)
        if env.get('FINK_STREAMS_FLUTTER'):
            flutter=env['FINK_STREAMS_FLUTTER']
            flutter_env=dict(os.environ,FINK_STREAMS_URL=f'http://127.0.0.1:{edge}',FINK_STREAMS_TOKEN=jwt(key,7))
            result=subprocess.run([flutter,'test','--no-pub','--reporter','expanded','test/streams_server_test.dart'],
                cwd=ROOT/'front/member-app',env=flutter_env,capture_output=True)
            print(result.stdout.decode('utf8',errors='replace')[-3000:],flush=True)
            if result.returncode:
                print(result.stderr.decode('utf8',errors='replace')[-1500:],flush=True)
                raise RuntimeError('Actual Flutter Streams regression failed')
