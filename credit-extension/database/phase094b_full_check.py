"""Full V001-V019 schema and real-party boundary tests in a NEW private cluster only.

Immutable migration bodies are executed verbatim. The leading environment guard's
15432 literal is adapted IN MEMORY to the private random port, after verifying the
owned data directory and connection identity. Original files/production guards stay unchanged.
This is not a development Flyway execution and creates no team database/schema.
"""
import hashlib,json,re,os,subprocess,socket,time,ssl,secrets,urllib.request,urllib.error,sys
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime,timezone,timedelta
from pathlib import Path
from uuid import uuid4
import psycopg
from psycopg import sql
import pg_runtime as pg
from phase094_isolated_check import isolated_cluster

ROOT=pg.ROOT
LOCAL=pg.LOCAL
RESULT=LOCAL/'phase094b-results.json'

def http_proxy_check(result,check):
    """Actual Java server1 client/security test -> mTLS credit API -> this private PostgreSQL."""
    with socket.socket() as probe:probe.bind(('127.0.0.1',18082))
    directory=LOCAL/('phase094b-tls-'+uuid4().hex);directory.mkdir()
    env=dict(os.environ,CREDIT_TEST_P12_PASSWORD=secrets.token_urlsafe(32))
    openssl=Path('C:/Program Files/Git/mingw64/bin/openssl.exe')
    def run(*args):subprocess.run([str(openssl),*args],cwd=directory,env=env,stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL,check=True,creationflags=pg.NO_WINDOW)
    run('req','-x509','-newkey','rsa:2048','-nodes','-keyout','ca.key','-out','ca.crt','-days','1','-subj','/CN=credit-phase094b-test-ca','-addext','basicConstraints=critical,CA:TRUE','-addext','keyUsage=critical,keyCertSign,cRLSign')
    for name,cn,usage in [('server','localhost','serverAuth'),('client','external-server','clientAuth')]:
        run('req','-newkey','rsa:2048','-nodes','-keyout',name+'.key','-out',name+'.csr','-subj','/CN='+cn)
        ext='basicConstraints=critical,CA:FALSE\nkeyUsage=critical,digitalSignature,keyEncipherment\nsubjectKeyIdentifier=hash\nauthorityKeyIdentifier=keyid,issuer\nextendedKeyUsage='+usage+'\n'+('subjectAltName=DNS:localhost,IP:127.0.0.1\n' if name=='server' else '')
        (directory/(name+'.ext')).write_text(ext,encoding='ascii')
        run('x509','-req','-in',name+'.csr','-CA','ca.crt','-CAkey','ca.key','-CAcreateserial','-out',name+'.crt','-days','1','-extfile',name+'.ext')
    run('pkcs12','-export','-in','client.crt','-inkey','client.key','-out','client.p12','-passout','env:CREDIT_TEST_P12_PASSWORD')
    env.update(CREDIT_DB_PASSWORD=pg.credentials()['fink_credit_app'],CREDIT_DB_PORT=str(pg.PORT),CREDIT_DB_URL='jdbc:postgresql://127.0.0.1:'+str(pg.PORT)+'/fink_credit_dev',CREDIT_INFRASTRUCTURE_ENABLED='true',CREDIT_DB_ENABLED='true',CREDIT_REDIS_ENABLED='false',CREDIT_MIGRATIONS_ENABLED='false',JAVA_HOME='C:/Program Files/Eclipse Adoptium/jdk-17.0.20.101-hotspot')
    args=[env['JAVA_HOME']+'/bin/java.exe','-jar',str(ROOT/'credit-api/build/libs/credit-api-0.0.1-SNAPSHOT.jar'),'--spring.profiles.active=fink-bridge','--credit.bridge.enabled=true','--credit.bridge.approval-enabled=true','--credit.bridge.recommendation-cap=5000000','--credit.bridge.recommendation-rate=0.08','--server.port=18082','--server.ssl.enabled=true','--server.ssl.client-auth=need','--server.ssl.bundle=phase094b-test']
    for prop,file in [('keystore.certificate','server.crt'),('keystore.private-key','server.key'),('truststore.certificate','ca.crt')]:args.append('--spring.ssl.bundle.pem.phase094b-test.'+prop+'='+(directory/file).as_uri())
    tls=ssl.create_default_context(cafile=str(directory/'ca.crt'));tls.load_cert_chain(str(directory/'client.crt'),str(directory/'client.key'))
    opener=urllib.request.build_opener(urllib.request.ProxyHandler({}),urllib.request.HTTPSHandler(context=tls))
    subject=str(uuid4().int % (2**60)+10000)
    with (directory/'credit-api.log').open('wb') as log:process=subprocess.Popen(args,env=env,stdout=log,stderr=subprocess.STDOUT,creationflags=pg.NO_WINDOW)
    try:
        for _ in range(150):
            if process.poll() is not None:raise RuntimeError('PRIVATE_CREDIT_API_START_FAILED')
            now=int(time.time());headers={'X-Fink-Issuer':'fink-server1','X-Fink-Audience':'fink-credit','X-Fink-Subject':subject,'X-Fink-Kind':'CUSTOMER','X-Fink-Verified-At':str(now),'X-Fink-Expires-At':str(now+20),'X-Fink-Capability':'NONE'}
            try:
                with opener.open(urllib.request.Request('https://127.0.0.1:18082/internal/fink/identity',headers=headers,method='POST'),timeout=3) as reply:
                    if reply.status==200:break
            except (urllib.error.URLError,ConnectionError,TimeoutError):pass
            time.sleep(.2)
        else:raise RuntimeError('PRIVATE_CREDIT_API_TIMEOUT')
        env.update(CREDIT_TEST_BRIDGE_URL='https://127.0.0.1:18082',CREDIT_TEST_CERT_DIR=str(directory),CREDIT_TEST_SUBJECT=subject,CREDIT_TEST_FULL_SCHEMA='true')
        command=[str(ROOT.parent/'external-server/gradlew.bat'),'--gradle-user-home',str(ROOT/'.cache/gradle'),'--no-daemon','--offline','test','--tests','external.credit.CreditIdentityIntegrationTest.realFinancialProxyOverMtlsWhenFixtureProvided']
        with (directory/'server1-proxy-test.log').open('wb') as log:
            completed=subprocess.run(command,cwd=ROOT.parent/'external-server',env=env,stdout=log,stderr=subprocess.STDOUT,creationflags=pg.NO_WINDOW,timeout=180)
        check('SERVER1_JAVA_PROXY_MTLS_PG',completed.returncode==0)
        result['http_scope']='SIGNED_FIXTURE_JWT_COOKIE_CSRF;ACTUAL_JAVA_CLIENT_MTLS_CREDIT_SERVICE_AND_PG;MOCK_STAFF_DB_AND_PLATFORM_SNAPSHOT'
    finally:
        if process.poll() is None:process.terminate();process.wait(timeout=20)

def main(max_version=19,extra=None,include_http=True):
    result={'status':'IN_PROGRESS','checks':[],'development_db_migrated':False,'team_db_used':False,'migrations':[]}
    def check(name,condition):
        if not condition:raise AssertionError(name)
        result['checks'].append(name)
    def connect(role='fink_credit_app'):
        pg.own_running_cluster()
        assert pg.PORT!=15432 and pg.DATA.resolve().is_relative_to(LOCAL.resolve())
        c=psycopg.connect(host='127.0.0.1',port=pg.PORT,dbname='fink_credit_dev',user=role,password=pg.credentials()[role],connect_timeout=3)
        assert c.execute('SELECT current_database(),current_user,inet_server_port(),host(inet_server_addr())').fetchone()==('fink_credit_dev',role,pg.PORT,'127.0.0.1');c.rollback()
        return c
    def denied(name,action,expected):
        try:action()
        except psycopg.Error as e:
            check(name,e.diag.message_primary.startswith(expected));return
        raise AssertionError('REJECTION_MISSING_'+name)
    def value(query,args=(),role='fink_credit_app'):
        with connect(role) as c:return c.execute(query,args).fetchone()[0]
    def actor(kind,subject):return value('SELECT credit.resolve_fink_identity(%s,%s)',(kind,subject))
    def snapshot(subject,account=7,**changes):
        s={'memberSubject':subject,'memberVerified':True,'source':'FINK_LIVE','observedAt':datetime.now(timezone.utc).isoformat(),'fds':'CLEAR','explanation':'CLEAR','accounts':[{'accountId':account,'accountState':'ACTIVE','frozen':'CLEAR'}]}
        s.update(changes);return json.dumps(s)
    def submit(who,subject,account=7,evidence=None):
        return value("SELECT application_id FROM credit.submit_fink_application(%s,%s,5000000,10,5000000,.08,%s::jsonb,clock_timestamp()+interval '20 seconds')",(who,account,evidence or snapshot(subject,account)))
    def review(staff,aid,evidence,authorized=True):
        return value("SELECT application_id FROM credit.review_fink_application(%s,%s,true,5000000,.08,'isolated approval',%s,clock_timestamp()+interval '20 seconds',%s::jsonb)",(staff,aid,authorized,evidence))
    try:
      with isolated_cluster():
        # Only the NEW private HBA is extended for its dedicated app/migrator accounts.
        (pg.DATA/'pg_hba.conf').write_text('host all credit_owner 127.0.0.1/32 scram-sha-256\nhost fink_credit_dev fink_credit_app 127.0.0.1/32 scram-sha-256\nhost fink_credit_dev fink_credit_migrator 127.0.0.1/32 scram-sha-256\nhost all all 0.0.0.0/0 reject\nhost all all ::0/0 reject\n',encoding='utf-8')
        pg.run_pg([str(pg.PG_BIN/'pg_ctl.exe'),'-D',str(pg.DATA),'reload'])
        with pg.connection('credit_owner','postgres',autocommit=True) as c:
            for name in ['fink_credit_app','fink_credit_migrator']:
                if name=='fink_credit_migrator':c.execute('CREATE ROLE fink_credit_migrator NOLOGIN')
                c.execute(sql.SQL('ALTER ROLE {} LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE PASSWORD {}').format(sql.Identifier(name),sql.Literal(pg.credentials()[name])))
            c.execute('CREATE DATABASE fink_credit_dev OWNER fink_credit_migrator')
        with connect('credit_owner') as c:
            c.execute("CREATE SCHEMA credit AUTHORIZATION fink_credit_migrator;CREATE SCHEMA credit_guard;CREATE TABLE credit_guard.environment_marker(singleton boolean PRIMARY KEY DEFAULT true CHECK(singleton),project_code text NOT NULL);INSERT INTO credit_guard.environment_marker VALUES(true,'credit-extension-dev-v1');GRANT USAGE ON SCHEMA credit_guard TO fink_credit_app,fink_credit_migrator;GRANT SELECT ON credit_guard.environment_marker TO fink_credit_app,fink_credit_migrator;GRANT USAGE ON SCHEMA credit TO fink_credit_app;REVOKE CREATE ON SCHEMA public FROM PUBLIC;ALTER DEFAULT PRIVILEGES FOR ROLE fink_credit_migrator IN SCHEMA credit GRANT SELECT,INSERT,UPDATE ON TABLES TO fink_credit_app")
        with connect('credit_owner') as c:
            # Same TEMP restriction as the approved development role; only this NEW private DB.
            c.execute('REVOKE TEMPORARY ON DATABASE fink_credit_dev FROM PUBLIC,fink_credit_app')
            # Empty permission fixture, NOT Flyway execution/history. No fabricated success/version rows.
            # The separate development/Flyway history assertion must remain deselected here.
            c.execute('SET LOCAL ROLE fink_credit_migrator;CREATE TABLE credit.flyway_schema_history(description text);REVOKE ALL ON credit.flyway_schema_history FROM PUBLIC,fink_credit_app;GRANT SELECT ON credit.flyway_schema_history TO fink_credit_app')
        legacy=uuid4();principal=uuid4();contract=uuid4();before=None
        for file in sorted((ROOT/'database/migrations').glob('V*.sql')):
            version=int(file.name.split('__')[0][1:])
            if version>max_version:continue
            assert 1<=version<=max_version
            source=file.read_text(encoding='utf-8-sig');adapted=source
            guard=re.search(r'\bDO\s+\$\$.*?\$\$;',source,re.S)
            if guard and guard.start()<250:
                head=guard.group();adapted=source[:guard.start()]+head.replace('15432',str(pg.PORT))+source[guard.end():]
                assert adapted[adapted.index('$$;',guard.start())+3:]==source[guard.end():]
            with connect('fink_credit_migrator') as c:
                c.execute(adapted)
            result['migrations'].append({'version':version,'source_sha256':hashlib.sha256(file.read_bytes()).hexdigest(),'guard_port_adapted':adapted!=source})
            if version==17:
                with connect('fink_credit_migrator') as c:
                    c.execute("INSERT INTO credit.test_member(member_id,display_name) VALUES(%s,'isolated legacy')",(legacy,))
                    c.execute("INSERT INTO credit.ledger_account(ledger_account_id,code,account_class,normal_side) VALUES(%s,'ISOLATED-LEGACY','ASSET','DEBIT')",(principal,))
                    c.execute("INSERT INTO credit.loan_contract(contract_id,member_id,principal_ledger_account_id,agreed_limit,status,start_date,maturity_date,annual_rate,payment_day,created_at,updated_at) VALUES(%s,%s,%s,500000,'ACTIVE',current_date,(current_date+interval '1 year')::date,.08,10,clock_timestamp(),clock_timestamp())",(contract,legacy,principal))
                    before=c.execute('SELECT to_jsonb(c)::text FROM credit.loan_contract c WHERE contract_id=%s',(contract,)).fetchone()[0]
        check('ALL_MIGRATIONS',len(result['migrations'])==max_version)
        check('LEGACY_CONTRACT_PRESERVED',value('SELECT to_jsonb(c)::text FROM credit.loan_contract c WHERE contract_id=%s',(contract,))==before)
        check('LEGACY_TEST_PARTY_BACKFILLED',value("SELECT source FROM credit.party WHERE party_id=%s",(legacy,))=='TEST')
        customer=actor('CUSTOMER',7001);staff=actor('STAFF',8001);other=actor('CUSTOMER',7002)
        check('STABLE_LOGIN_MAPPING',actor('CUSTOMER',7001)==customer)
        denied('UNKNOWN_ACCOUNT_BLOCKED',lambda:submit(customer,7001,evidence=snapshot(7001,accounts=[{'accountId':7,'accountState':'UNKNOWN','frozen':'CLEAR'}])),'CREDIT_PLATFORM_STATE_UNKNOWN')
        denied('EXPIRED_SNAPSHOT_BLOCKED',lambda:submit(customer,7001,evidence=snapshot(7001,observedAt=(datetime.now(timezone.utc)-timedelta(seconds=60)).isoformat())),'CREDIT_ELIGIBILITY_EXPIRED')
        denied('FUTURE_SNAPSHOT_BLOCKED',lambda:submit(customer,7001,evidence=snapshot(7001,observedAt=(datetime.now(timezone.utc)+timedelta(seconds=30)).isoformat())),'CREDIT_ELIGIBILITY_EXPIRED')
        denied('FDS_RESTRICTION_BLOCKED',lambda:submit(customer,7001,evidence=snapshot(7001,fds='RESTRICTED')),'CREDIT_PLATFORM_RESTRICTED')
        denied('WRONG_SUBJECT_BLOCKED',lambda:submit(customer,7001,evidence=snapshot(7002)),'CREDIT_PLATFORM_STATE_UNKNOWN')
        denied('FIXTURE_CANNOT_BECOME_LIVE',lambda:submit(customer,7001,evidence=snapshot(7001,source='TEST_FIXTURE')),'CREDIT_PLATFORM_STATE_UNKNOWN')
        app=submit(customer,7001)
        denied('DUPLICATE_APPLICATION_BLOCKED',lambda:submit(customer,7001),'CREDIT_OPEN_APPLICATION_EXISTS')
        denied('NO_APPROVAL_CAPABILITY',lambda:review(staff,app,snapshot(7001),False),'CREDIT_FORBIDDEN')
        denied('CUSTOMER_CANNOT_APPROVE',lambda:review(customer,app,snapshot(7001)),'CREDIT_FORBIDDEN')
        denied('APPROVAL_RECHECKS_FDS',lambda:review(staff,app,snapshot(7001,explanation='RESTRICTED')),'CREDIT_PLATFORM_RESTRICTED')
        review(staff,app,snapshot(7001))
        pending=value('SELECT pending_contract_id FROM credit.fink_application_binding WHERE application_id=%s',(app,))
        check('REAL_PENDING_CONTRACT',value("SELECT status='AGREEMENT_PENDING' AND used_principal=0 AND member_id=%s FROM credit.loan_contract WHERE contract_id=%s",(customer,pending)))
        check('NO_TEST_MEMBER_IMPERSONATION',value('SELECT count(*) FROM credit.test_member WHERE member_id=%s',(customer,))==0)
        denied('REAL_PARTY_CANNOT_BECOME_TEST_MEMBER',lambda:value("INSERT INTO credit.test_member(member_id,display_name) VALUES(%s,'isolated forbidden') RETURNING member_id",(customer,)),'CREDIT_TEST_PARTY_REQUIRED')
        free_test=uuid4()
        with connect('fink_credit_migrator') as c:c.execute("INSERT INTO credit.test_member(member_id,display_name) VALUES(%s,'isolated free test')",(free_test,))
        denied('TEST_MEMBER_IDENTITY_CANNOT_BE_REPLACED',lambda:value('UPDATE credit.test_member SET member_id=%s WHERE member_id=%s RETURNING member_id',(customer,free_test)),'CREDIT_PARTY_IDENTITY_IMMUTABLE')
        check('NO_TEST_CASH_ACCOUNT',value('SELECT count(*) FROM credit.customer_account WHERE member_id=%s',(customer,))==0)
        check('ACTUAL_STAFF_RECORDED',value('SELECT staff_id FROM credit.application_review WHERE application_id=%s',(app,))==staff)
        check('APP_VIEW_PERMITTED',value('SELECT platform_subject FROM credit.fink_application_overview WHERE application_id=%s',(app,))==7001)
        denied('DIRECT_LIVE_ACTIVATION_BLOCKED',lambda:value("UPDATE credit.loan_contract SET status='ACTIVE',version=version+1,updated_at=clock_timestamp() WHERE contract_id=%s RETURNING contract_id",(pending,)),'CREDIT_LIVE_DEPENDENCY_UNAVAILABLE')
        denied('DEMO_WORKFLOW_REJECTS_REAL_PARTY',lambda:value('SELECT application_id FROM credit.submit_application(%s,500000,10,500000,.08)',(other,)),'CREDIT_FORBIDDEN')
        denied('DUPLICATE_REVIEW_BLOCKED',lambda:review(staff,app,snapshot(7001)),'CREDIT_APPLICATION_STATE_CONFLICT')
        racer=actor('CUSTOMER',7003)
        def race(_):
            try:submit(racer,7003,9);return 'SUCCESS'
            except psycopg.Error as e:return e.diag.message_primary
        with ThreadPoolExecutor(max_workers=2) as pool:outcomes=list(pool.map(race,range(2)))
        check('CONCURRENT_APPLICATIONS_SERIALIZED',sorted(outcomes)==['CREDIT_OPEN_APPLICATION_EXISTS','SUCCESS'])
        failing=actor('CUSTOMER',7004);failed_app=submit(failing,7004,10)
        with connect('fink_credit_migrator') as c:
            c.execute("CREATE FUNCTION credit.phase094b_fail() RETURNS trigger LANGUAGE plpgsql AS $$BEGIN RAISE EXCEPTION 'CREDIT_PHASE094B_TEST_FAILURE';END $$;CREATE TRIGGER zzzz_phase094b_fail BEFORE INSERT ON credit.loan_contract FOR EACH ROW EXECUTE FUNCTION credit.phase094b_fail()")
        denied('PENDING_CONTRACT_FAILURE_INJECTED',lambda:review(staff,failed_app,snapshot(7004,10)),'CREDIT_PHASE094B_TEST_FAILURE')
        check('REVIEW_FAILURE_FULL_ROLLBACK',value("SELECT a.status='SUBMITTED' AND b.pending_contract_id IS NULL AND NOT EXISTS(SELECT 1 FROM credit.application_review r WHERE r.application_id=a.application_id) FROM credit.loan_application a JOIN credit.fink_application_binding b USING(application_id) WHERE a.application_id=%s",(failed_app,)))
        with connect('fink_credit_migrator') as c:c.execute('DROP TRIGGER zzzz_phase094b_fail ON credit.loan_contract;DROP FUNCTION credit.phase094b_fail()')
        check('REJECTION_CREATES_NO_CONTRACT',value("SELECT status FROM credit.review_fink_application(%s,%s,false,NULL,NULL,'isolated refusal',true,clock_timestamp()+interval '20 seconds',NULL)",(staff,failed_app))=='REJECTED')
        # Reuse existing financial test helpers against this private cluster only; no full regression replay.
        sys.path.insert(0,str(ROOT/'database/tests'))
        from test_drawdown import seed,call,totals
        from test_repayment import approve,repay
        with connect('credit_owner') as c:
            d=seed(c,limit=5000000);approve(c,d);c.execute('SET LOCAL ROLE fink_credit_app')
            call(c,d,3000000,'draw-first');repay(c,d,1000000,'repay-part');call(c,d,2000000,'draw-second');repay(c,d,4000000,'repay-all')
            c.execute('SET CONSTRAINTS ALL IMMEDIATE')
            check('LEGACY_DRAW_REPAY_ENGINE_REGRESSION',totals(c,d)==(0,0,4))
            check('LEGACY_ZERO_PRINCIPAL_STAYS_ACTIVE',c.execute('SELECT status FROM credit.loan_contract WHERE contract_id=%s',(d['contract'],)).fetchone()[0]=='ACTIVE')
            c.rollback()
        check('LEGACY_DATA_STILL_PRESERVED',value('SELECT to_jsonb(c)::text FROM credit.loan_contract c WHERE contract_id=%s',(contract,))==before)
        # Execute the exact new read-only repository query on isolated schema fixtures, not team DB1.
        java=(ROOT.parent/'external-server/src/main/java/external/incident/IncidentRepository.java').read_text(encoding='utf-8')
        query=re.search(r'@Query\(value = """(.*?)""" \+ RELEASED_STAGE \+ """(.*?)""", nativeQuery = true\)\s+CreditRestrictionSummary',java,re.S)
        released=re.search(r'String RELEASED_STAGE = "([^"]+)"',java).group(1)
        assert query
        aggregate=(query.group(1)+released+query.group(2)).replace(':memberId','%s')
        with connect('credit_owner') as c:
            c.execute('CREATE TABLE public.account(account_id bigint PRIMARY KEY,member_id bigint);CREATE TABLE public.transfer(request_id bigint PRIMARY KEY,account_id bigint,status text);CREATE TABLE public.incident(case_id bigint PRIMARY KEY,request_id bigint);CREATE TABLE public.progress(event_id bigint PRIMARY KEY,case_id bigint,stage text,created_at timestamp)')
            c.execute("INSERT INTO public.account VALUES(1,100),(2,200);INSERT INTO public.transfer VALUES(10,1,'완료'),(20,2,'완료')")
            def restriction():return c.execute(aggregate,(100,)).fetchone()
            check('FDS_EMPTY_CASES_ARE_SCOPED',restriction()==(1,'1',0,0,0))
            c.execute('INSERT INTO public.incident VALUES(1,10),(2,20)')
            check('FDS_MISSING_PROGRESS_IS_UNKNOWN',restriction()==(1,'1',1,0,0))
            c.execute("INSERT INTO public.progress VALUES(1,1,'상신',clock_timestamp()),(2,2,'탐지',clock_timestamp())")
            check('FDS_APPROVAL_NOT_BANK_RELEASE',restriction()==(1,'1',0,1,0))
            c.execute("INSERT INTO public.progress VALUES(3,1,'동결해제',clock_timestamp()+interval '1 second')")
            check('FDS_LATEST_RELEASE_AND_OTHER_OWNER',restriction()==(1,'1',0,0,0))
            c.execute("UPDATE public.transfer SET status='처리중' WHERE request_id=10")
            check('FDS_PENDING_REQUEST_IS_RESTRICTED',restriction()==(1,'1',0,0,1))
        # Preserve the original no-activation invariant for ALL original boundary fixtures.
        # Approved live-finance scenarios may create and activate their own distinct contracts.
        with connect() as c:boundary_contracts=[r[0] for r in c.execute("SELECT c.contract_id FROM credit.loan_contract c JOIN credit.party p ON p.party_id=c.member_id WHERE p.source='FINK'").fetchall()]
        if extra:extra(connect,check,result)
        if include_http:http_proxy_check(result,check)
        check('HTTP_DID_NOT_CREATE_TEST_CASH',value("SELECT count(*) FROM credit.customer_account c JOIN credit.party p ON p.party_id=c.member_id WHERE p.source='FINK'")==0)
        check('HTTP_DID_NOT_ACTIVATE_OR_DRAW',value("SELECT count(*) FROM credit.loan_contract WHERE contract_id=ANY(%s) AND(status<>'AGREEMENT_PENDING' OR used_principal<>0)",(boundary_contracts,))==0)
        result['status']='PASS';result['scope']='FULL_SCHEMA_SQL_WITH_OWN_TEMP_PORT_GUARDS;NO_DEVELOPMENT_FLYWAY'
        print('CREDIT_PRIVATE_SCHEMA_PASS',len(result['checks']),'checks; V001-V'+str(max_version).zfill(3)+'; private cluster only')
    except Exception as e:
        result['status']='FAIL';result['failure_type']=type(e).__name__
        if isinstance(e,psycopg.Error):result['failure_sqlstate']=e.sqlstate;result['failure_primary']=e.diag.message_primary
        elif isinstance(e,AssertionError):result['failure_assertion']=str(e)
        raise
    finally:RESULT.write_text(json.dumps(result,indent=2),encoding='utf-8')

if __name__=='__main__':
    try:main()
    except Exception as e:raise SystemExit('PHASE094B_FAILED '+type(e).__name__+'; inspect ignored result, no secrets printed') from None
