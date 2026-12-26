"""Isolated test CA/client/server keys only; real credit TLS and PG, no team DB or production certs."""
import os,json,ssl,socket,subprocess,time,urllib.request,urllib.error,secrets
from pathlib import Path
from uuid import uuid4
from pg_runtime import ROOT,LOCAL,credentials,connection,NO_WINDOW

def main():
    with connection():pass
    with socket.socket() as probe:probe.bind(('127.0.0.1',18082))
    directory=LOCAL/('phase093-mtls-'+str(uuid4()));directory.mkdir()
    openssl=Path('C:/Program Files/Git/mingw64/bin/openssl.exe')
    env=dict(os.environ,CREDIT_TEST_P12_PASSWORD=secrets.token_urlsafe(32))
    def run(*args):subprocess.run([str(openssl),*args],cwd=directory,env=env,stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL,check=True)
    run('req','-x509','-newkey','rsa:2048','-nodes','-keyout','ca.key','-out','ca.crt','-days','1','-subj','/CN=credit-isolated-ca','-addext','basicConstraints=critical,CA:TRUE','-addext','keyUsage=critical,keyCertSign,cRLSign')
    for name,cn,usage in [('server','localhost','serverAuth'),('client','external-server','clientAuth'),('wrong','other-service','clientAuth')]:
        run('req','-newkey','rsa:2048','-nodes','-keyout',name+'.key','-out',name+'.csr','-subj','/CN='+cn)
        ext='basicConstraints=critical,CA:FALSE\nkeyUsage=critical,digitalSignature,keyEncipherment\nsubjectKeyIdentifier=hash\nauthorityKeyIdentifier=keyid,issuer\nextendedKeyUsage='+usage+'\n'+('subjectAltName=DNS:localhost,IP:127.0.0.1\n' if name=='server' else '')
        (directory/(name+'.ext')).write_text(ext,encoding='ascii')
        run('x509','-req','-in',name+'.csr','-CA','ca.crt','-CAkey','ca.key','-CAcreateserial','-out',name+'.crt','-days','1','-extfile',name+'.ext')
    run('pkcs12','-export','-in','client.crt','-inkey','client.key','-out','client.p12','-passout','env:CREDIT_TEST_P12_PASSWORD')
    env.update(CREDIT_DB_PASSWORD=credentials()['fink_credit_app'],CREDIT_INFRASTRUCTURE_ENABLED='true',CREDIT_DB_ENABLED='true',CREDIT_REDIS_ENABLED='false',CREDIT_MIGRATIONS_ENABLED='false',JAVA_HOME='C:/Program Files/Eclipse Adoptium/jdk-17.0.20.101-hotspot')
    args=[env['JAVA_HOME']+'/bin/java.exe','-jar',str(ROOT/'credit-api/build/libs/credit-api-0.0.1-SNAPSHOT.jar'),'--spring.profiles.active=fink-bridge','--credit.bridge.enabled=true','--credit.bridge.approval-enabled=true','--server.port=18082','--server.ssl.enabled=true','--server.ssl.client-auth=need','--server.ssl.bundle=bridge-test']
    for prop,file in [('keystore.certificate','server.crt'),('keystore.private-key','server.key'),('truststore.certificate','ca.crt')]:args.append('--spring.ssl.bundle.pem.bridge-test.'+prop+'='+ (directory/file).as_uri())
    context=ssl.create_default_context(cafile=str(directory/'ca.crt'));context.load_cert_chain(str(directory/'client.crt'),str(directory/'client.key'))
    subject=str(uuid4().int % (2**62)+1);result={'status':'IN_PROGRESS','checks':0}
    def call(ctx,**override):
        now=int(time.time());headers={'X-Fink-Issuer':'fink-server1','X-Fink-Audience':'fink-credit','X-Fink-Subject':subject,'X-Fink-Kind':'CUSTOMER','X-Fink-Verified-At':str(now),'X-Fink-Expires-At':str(now+20),'X-Fink-Capability':'NONE'};headers.update(override)
        try:
            # Dedicated loopback must not traverse a machine-wide outbound HTTPS proxy.
            opener=urllib.request.build_opener(urllib.request.ProxyHandler({}),urllib.request.HTTPSHandler(context=ctx))
            with opener.open(urllib.request.Request('https://127.0.0.1:18082/internal/fink/identity',headers=headers,method='POST'),timeout=3) as r:return r.status,json.load(r)
        except urllib.error.HTTPError as e:return e.code,json.load(e)
    with (directory/'server.log').open('wb') as log:process=subprocess.Popen(args,env=env,stdout=log,stderr=subprocess.STDOUT,creationflags=NO_WINDOW)
    try:
        for _ in range(120):
            if process.poll() is not None:raise RuntimeError('OWNED_TLS_SERVICE_START_FAILED')
            try:
                code,first=call(context)
                result['last_status']=code;result['last_code']=first.get('code')
                if code==200:break
            except Exception as e:
                result['last_exception']=type(e).__name__;result['last_reason_type']=type(getattr(e,'reason',None)).__name__
                if isinstance(getattr(e,'reason',None),ssl.SSLCertVerificationError):
                    result['certificate_verify_message']=e.reason.verify_message;raise
            time.sleep(.2)
        else:raise RuntimeError('OWNED_TLS_SERVICE_TIMEOUT')
        assert call(context)[1]['identityId']==first['identityId'];result['checks']+=1
        wrong=ssl.create_default_context(cafile=str(directory/'ca.crt'));wrong.load_cert_chain(str(directory/'wrong.crt'),str(directory/'wrong.key'));assert call(wrong)[0]==401;result['checks']+=1
        assert call(context,**{'X-Fink-Expires-At':str(int(time.time())-1)})[0]==401;result['checks']+=1
        assert call(context,**{'X-Fink-Capability':'CREDIT_APPROVE'})[0]==401;result['checks']+=1
        no_cert=ssl.create_default_context(cafile=str(directory/'ca.crt'))
        try:call(no_cert);raise AssertionError('NO_CERT_ACCEPTED')
        except (ssl.SSLError,urllib.error.URLError,ConnectionError):result['checks']+=1
        try:
            with socket.create_connection(('127.0.0.1',18082)) as raw:
                with context.wrap_socket(raw,server_hostname='wrong.invalid'):raise AssertionError('HOSTNAME_NOT_VERIFIED')
        except ssl.SSLCertVerificationError:result['checks']+=1
        env.update(CREDIT_TEST_BRIDGE_URL='https://127.0.0.1:18082',CREDIT_TEST_CERT_DIR=str(directory),CREDIT_TEST_SUBJECT=subject)
        command=[str(ROOT.parent/'external-server/gradlew.bat'),'--gradle-user-home',str(ROOT/'.cache/gradle'),'--no-daemon','--offline','test','--tests','external.credit.CreditIdentityIntegrationTest.realIsolatedMtlsClientWhenFixtureProvided']
        with (directory/'server1-client-test.log').open('wb') as log:completed=subprocess.run(command,cwd=ROOT.parent/'external-server',env=env,stdout=log,stderr=subprocess.STDOUT,creationflags=NO_WINDOW)
        if completed.returncode:raise RuntimeError('SERVER1_REAL_MTLS_CLIENT_TEST_FAILED')
        result.update(status='PASS',server1_actual_mtls_client='PASS');print('ISOLATED_MTLS_PASS',result['checks'],'TLS checks + actual server1 HttpClient test')
    except Exception:
        result['status']='FAIL';raise
    finally:
        if process.poll() is None:process.terminate();process.wait(timeout=15)
        (LOCAL/'phase093-mtls-results.json').write_text(json.dumps(result),encoding='utf-8')

if __name__=='__main__':
    try:main()
    except Exception as e:raise SystemExit('ISOLATED_MTLS_FAILED '+type(e).__name__+'; see ignored local test logs') from None
