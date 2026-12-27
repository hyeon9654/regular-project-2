"""Local fake mTLS platform gateway only. Never calls Fink, Redis, a bank or SOLAPI."""
import os,json,ssl,socket,subprocess,secrets,threading,time
from http.server import BaseHTTPRequestHandler,ThreadingHTTPServer
from datetime import datetime,timezone,timedelta
from uuid import uuid4
from pathlib import Path
from pg_runtime import ROOT,LOCAL,NO_WINDOW

def main():
 directory=LOCAL/('platform-fixture-'+uuid4().hex);directory.mkdir();env=dict(os.environ,CREDIT_PLATFORM_TEST_PASSWORD=secrets.token_urlsafe(32))
 openssl=Path('C:/Program Files/Git/mingw64/bin/openssl.exe')
 def run(*args):subprocess.run([str(openssl),*args],cwd=directory,env=env,stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL,check=True,creationflags=NO_WINDOW)
 run('req','-x509','-newkey','rsa:2048','-nodes','-keyout','ca.key','-out','ca.crt','-days','1','-subj','/CN=local-platform-fixture','-addext','basicConstraints=critical,CA:TRUE','-addext','keyUsage=critical,keyCertSign,cRLSign')
 for name,cn,usage in [('server','localhost','serverAuth'),('client','fink-credit','clientAuth')]:
  run('req','-newkey','rsa:2048','-nodes','-keyout',name+'.key','-out',name+'.csr','-subj','/CN='+cn)
  (directory/(name+'.ext')).write_text('basicConstraints=critical,CA:FALSE\nkeyUsage=critical,digitalSignature,keyEncipherment\nsubjectKeyIdentifier=hash\nauthorityKeyIdentifier=keyid,issuer\nextendedKeyUsage='+usage+'\n'+('subjectAltName=DNS:localhost,IP:127.0.0.1\n' if name=='server' else ''),encoding='ascii')
  run('x509','-req','-in',name+'.csr','-CA','ca.crt','-CAkey','ca.key','-CAcreateserial','-out',name+'.crt','-days','1','-extfile',name+'.ext')
 run('pkcs12','-export','-in','client.crt','-inkey','client.key','-out','client.p12','-passout','env:CREDIT_PLATFORM_TEST_PASSWORD')
 stats={'snapshot_calls':0,'simulated_deliveries':0}
 class Handler(BaseHTTPRequestHandler):
  def log_message(self,*args):pass
  def answer(self,data):
   raw=json.dumps(data).encode();self.send_response(200);self.send_header('Content-Type','application/json');self.send_header('Content-Length',str(len(raw)));self.end_headers();self.wfile.write(raw)
  def do_GET(self):
   if not self.path.startswith('/internal/credit-platform/customers/'):
    self.send_error(404);return
   subject=int(self.path.rsplit('/',1)[1]);stats['snapshot_calls']+=1
   observed=datetime.now(timezone.utc)+(timedelta(seconds=60) if subject==9 else timedelta())
   self.answer({'memberSubject':subject,'memberVerified':True,'source':'FINK_LIVE','observedAt':observed.isoformat(),'fds':'CLEAR','explanation':'CLEAR','accounts':[{'accountId':9,'accountState':'UNKNOWN' if subject==8 else 'ACTIVE','frozen':'CLEAR'}]})
  def do_POST(self):
   if self.path!='/internal/credit-platform/agreements/sms':self.send_error(404);return
   body=json.loads(self.rfile.read(int(self.headers['Content-Length'])))
   assert body['purpose']=='FINK_CREDIT_AGREEMENT' and body['memberSubject']==7 and 'phone' not in body
   stats['simulated_deliveries']+=1
   # Discard the code immediately. No provider, storage, log or real message.
   self.answer({'challengeId':body['challengeId'],'deliveryState':'ACCEPTED'})
 server=ThreadingHTTPServer(('127.0.0.1',0),Handler);server.daemon_threads=True
 tls=ssl.create_default_context(ssl.Purpose.CLIENT_AUTH,cafile=str(directory/'ca.crt'));tls.verify_mode=ssl.CERT_REQUIRED;tls.load_cert_chain(str(directory/'server.crt'),str(directory/'server.key'));server.socket=tls.wrap_socket(server.socket,server_side=True)
 thread=threading.Thread(target=server.serve_forever,daemon=True);thread.start()
 env.update(CREDIT_PLATFORM_TEST_URL='https://127.0.0.1:'+str(server.server_port),CREDIT_PLATFORM_TEST_DIR=str(directory),JAVA_HOME='C:/Program Files/Eclipse Adoptium/jdk-17.0.20.101-hotspot')
 result={'status':'FAIL','scope':'ACTUAL_TLS_TO_LOCAL_FAKE_GATEWAY;NO_REAL_SMS_OR_FDS'}
 try:
  command=[str(ROOT/'credit-api/gradlew.bat'),'--gradle-user-home',str(ROOT/'.cache/gradle'),'--no-daemon','--offline','test','--tests','credit.integration.FinkPlatformMtlsTest']
  with (directory/'test.log').open('wb') as log:completed=subprocess.run(command,cwd=ROOT/'credit-api',env=env,stdout=log,stderr=subprocess.STDOUT,creationflags=NO_WINDOW,timeout=150)
  assert completed.returncode==0 and stats['snapshot_calls']==3 and stats['simulated_deliveries']==1
  result.update(status='PASS',**stats);print('PLATFORM_FIXTURE_PASS actual TLS; simulated delivery only')
 finally:
  server.shutdown();server.server_close();thread.join(timeout=5);(LOCAL/'platform-fixture-results.json').write_text(json.dumps(result),encoding='utf-8')
if __name__=='__main__':
 try:main()
 except Exception as e:raise SystemExit('PLATFORM_FIXTURE_FAILED '+type(e).__name__+'; inspect ignored test log') from None
