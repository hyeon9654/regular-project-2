"""Actual loopback HTTP acceptance flow; no mocked controllers, real dedicated PostgreSQL.

Only safe check labels/statuses are reported. Credentials and OTP remain in memory.
All committed UUID demo rows are preserved. Only the process launched here is stopped.
"""
import base64
import http.cookiejar
import json
import os
import time
import urllib.request
import urllib.error
from uuid import uuid4
from demo import setup,load,observe,launch,otp_value,clearance
from pg_runtime import connection,LOCAL

checks=[]


def check(ok,label):
    if not ok: raise RuntimeError(label)
    checks.append(label)


class Client:
    def __init__(self,name,values):
        self.opener=urllib.request.build_opener(urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()))
        self.authorization='Basic '+base64.b64encode((name+':'+values[name]['password']).encode()).decode()
        self.csrf=None
    def call(self,method,path,body=None,key=None,csrf=True,extra=None):
        headers={'Authorization':self.authorization,'Content-Type':'application/json'}
        if self.csrf:
            # Stateless Basic reauthentication may expire a CSRF cookie in the response.
            # Talend sends the acquired cookie/header pair explicitly on each mutation.
            headers['Cookie']='XSRF-TOKEN='+self.csrf
            if csrf: headers['X-XSRF-TOKEN']=self.csrf
        if key: headers['Idempotency-Key']=key
        headers.update(extra or {})
        data=json.dumps(body).encode() if body is not None else (b'' if method=='POST' else None)
        request=urllib.request.Request(base+path,data=data,headers=headers,method=method)
        try: response=self.opener.open(request,timeout=15)
        except urllib.error.HTTPError as e: response=e
        raw=response.read(); result=json.loads(raw) if raw else None
        check(bool(response.headers.get('X-Request-Id')),'request tracking header '+method+' '+path.split('/')[-1])
        return response.status,result
    def expect(self,status,method,path,body=None,key=None,**kwargs):
        code,result=self.call(method,path,body,key,**kwargs)
        check(code==status,f'HTTP {method} {path.split("/")[-1]} expected {status} got {code} safe-code '+(result.get('code','') if isinstance(result,dict) else ''))
        return result


def main():
    global base
    setup(new=True);values=load();observe(values)
    base='http://127.0.0.1:'+os.environ.get('CREDIT_API_PORT','18080')
    process=launch(values)
    try:
        for _ in range(150):
            if process.poll() is not None: raise RuntimeError('local demo process startup failed; safe local log available')
            try:
                with urllib.request.urlopen(base+'/health',timeout=1) as response:
                    if response.status==200: break
            except (urllib.error.URLError,TimeoutError): time.sleep(.2)
        else: raise RuntimeError('local demo startup timeout')
        clients={name:Client(name,values) for name in ['customer','other','staff']}
        customer,other,staff=[clients[n] for n in ['customer','other','staff']]
        for name,client in clients.items():
            auth=client.expect(200,'GET','/api/credit/auth');client.csrf=auth['csrfToken']
            check(auth['username']==name,'authenticated server-side identity '+name)
        with urllib.request.urlopen(base+'/health',timeout=5) as response:
            health=json.load(response)
            check(health['status']=='UP' and health['businessZone']=='Asia/Seoul','actual health UP in Seoul zone')
        try: urllib.request.urlopen(base+'/health/ready',timeout=5); raise RuntimeError('unexpected readiness status')
        except urllib.error.HTTPError as e:
            ready=json.load(e)
            check(e.code==503 and ready['database']=='UP' and ready['redis']=='NOT_CONFIGURED','honest readiness 503: dedicated database UP, Redis not configured')
        try: urllib.request.urlopen(base+'/api/credit/contracts',timeout=5); raise RuntimeError('anonymous access allowed')
        except urllib.error.HTTPError as e: check(e.code==401,'anonymous access 401')
        customer.expect(403,'GET','/api/credit/staff/applications')
        staff.expect(403,'GET','/api/credit/contracts')
        customer.expect(403,'POST','/api/credit/applications',{'requestedLimit':5000000,'paymentDay':15},csrf=False)
        customer.expect(400,'POST','/api/credit/applications',{'requestedLimit':499999,'paymentDay':15})
        observe(values)
        a=customer.expect(200,'POST','/api/credit/applications',{'requestedLimit':5000000,'paymentDay':15})
        aid=a['application_id'];path='/api/credit/applications/'+aid
        check(a['recommended_limit']==5000000 and a['status']=='SUBMITTED','educational recommendation persisted')
        check(len(customer.expect(200,'GET','/api/credit/applications'))==1,'customer application list ownership')
        customer.expect(409,'POST','/api/credit/applications',{'requestedLimit':5000000,'paymentDay':15})
        other.expect(403,'GET',path)
        sp='/api/credit/staff/applications/'+aid
        customer.expect(403,'POST',sp+'/decision',{'approve':True,'approvedLimit':5000000,'annualRate':.05,'reason':'forged'},extra={'X-Role':'STAFF'})
        staff.expect(200,'GET','/api/credit/staff/applications')
        staff.expect(200,'GET',sp)
        decision={'approve':True,'approvedLimit':5000000,'annualRate':.05,'reason':'Educational fixture review only; no DSR or real credit assessment'}
        a=staff.expect(200,'POST',sp+'/decision',decision)
        check(a['status']=='APPROVED' and a['contract_id'] is None,'staff approval cannot activate contract')
        staff.expect(409,'POST',sp+'/decision',decision)
        check(len(staff.expect(200,'GET',sp+'/reviews'))==1,'one immutable review history')
        a=customer.expect(200,'GET',path+'/conditions');version=a['conditions_version']
        terms=customer.expect(200,'GET','/api/credit/terms')[0]['terms_version']
        customer.expect(422,'POST',path+'/consent',{'conditionsVersion':str(uuid4()),'termsVersion':terms,'agree':True})
        customer.expect(400,'POST',path+'/consent',{'conditionsVersion':version,'termsVersion':terms,'agree':False})
        customer.expect(200,'POST',path+'/consent',{'conditionsVersion':version,'termsVersion':terms,'agree':True})
        challenge=customer.expect(200,'POST',path+'/otp');cid=challenge['challenge_id']
        check(set(challenge)=={'challenge_id','expires_at'},'OTP response contains no code or verifier')
        customer.expect(422,'POST',path+'/otp')
        activation={'challengeId':cid,'conditionsVersion':version}
        customer.expect(422,'POST',path+'/activate',activation)
        code=otp_value(cid);wrong='000000' if code!='000000' else '111111'
        customer.expect(422,'POST',path+'/otp/verify',{'challengeId':cid,'code':wrong})
        with connection('credit_owner') as c:
            check(c.execute('SELECT failures FROM credit.agreement_otp WHERE challenge_id=%s',(cid,)).fetchone()==(1,),'wrong OTP counter committed through HTTP')
        customer.expect(200,'POST',path+'/otp/verify',{'challengeId':cid,'code':code})
        with connection('credit_owner') as c: c.execute("UPDATE credit.drawdown_eligibility SET frozen='RESTRICTED' WHERE member_id=%s",(values['customer']['id'],))
        customer.expect(422,'POST',path+'/activate',activation)
        with connection('credit_owner') as c:
            check(c.execute('SELECT consumed_at FROM credit.agreement_otp WHERE challenge_id=%s',(cid,)).fetchone()==(None,),'failed activation leaves OTP unconsumed')
            c.execute("UPDATE credit.drawdown_eligibility SET frozen='CLEAR' WHERE member_id=%s",(values['customer']['id'],))
        observe(values)
        a=customer.expect(200,'POST',path+'/activate',activation);contract=a['contract_id'];cp='/api/credit/contracts/'+contract
        check(len(customer.expect(200,'GET','/api/credit/contracts'))==1,'customer contract list ownership')
        check(customer.expect(200,'POST',path+'/activate',activation)['contract_id']==contract,'activation replay does not duplicate contract')
        other.expect(403,'GET',cp)
        other.expect(403,'POST',cp+'/drawdowns',{'amount':1},'other-attempt')
        customer.expect(400,'POST',cp+'/drawdowns',{'amount':1})
        first=customer.expect(200,'POST',cp+'/drawdowns',{'amount':3000000},'flow-first')
        check(first['principalAfter']==3000000 and first['availableAfter']==2000000,'drawdown updates principal/available')
        preview=customer.expect(200,'POST',cp+'/payment-preview',{'amount':1000,'mode':'GENERAL'})
        check(preview['principal_paid']==1000 and preview['binding'] is False,'general repayment preview is explicit and nonbinding')
        customer.expect(200,'GET','/api/credit/operations/'+first['operationId'])
        other.expect(404,'GET','/api/credit/operations/'+first['operationId'])
        check(customer.expect(200,'GET',cp+'/invoices')==[],'actual invoice data confirms no billed priority debt for a new contract')
        paid=customer.expect(200,'POST',cp+'/repayments',{'amount':1000000},'flow-first')
        check(paid['principalAfter']==2000000 and paid['availableAfter']==3000000,'repayment restores principal limit')
        check(paid['operationId']!=first['operationId'],'same key is scoped by transaction kind')
        observe(values)
        customer.expect(200,'POST',cp+'/drawdowns',{'amount':2000000},'flow-second')
        final=customer.expect(200,'POST',cp+'/repayments',{'amount':4000000},'flow-final')
        check(final['principalAfter']==0 and final['availableAfter']==5000000 and final['depositBalanceAfter']==0,'full integrated principal/cash zero')
        state=customer.expect(200,'GET',cp+'/available-limit')
        check(state['status']=='ACTIVE' and state['available_limit']==5000000,'zero principal keeps ACTIVE contract')
        with connection('credit_owner') as c: c.execute("UPDATE credit.drawdown_eligibility SET fds='RESTRICTED' WHERE member_id=%s",(values['customer']['id'],))
        check(customer.expect(200,'POST',cp+'/drawdowns',{'amount':3000000},'flow-first')==first,'success replay ignores current restriction and returns original result')
        check(customer.expect(200,'POST',cp+'/repayments',{'amount':4000000},'flow-final')==final,'repayment replay is immutable')
        customer.expect(409,'POST',cp+'/drawdowns',{'amount':1},'flow-first')
        customer.expect(422,'POST',cp+'/drawdowns',{'amount':1},'new-restricted')
        observe(values)
        other_app=other.expect(200,'POST','/api/credit/applications',{'requestedLimit':500000,'paymentDay':28})
        rejected=staff.expect(200,'POST','/api/credit/staff/applications/'+other_app['application_id']+'/decision',{'approve':False,'reason':'Educational rejection path'})
        check(rejected['status']=='REJECTED' and rejected['contract_id'] is None,'HTTP rejection cannot activate a contract')
        with connection('credit_owner') as c:
            rows=c.execute("SELECT j.journal_id,sum(l.debit),sum(l.credit) FROM credit.journal j JOIN credit.journal_line l USING(journal_id) JOIN credit.drawdown_operation o USING(journal_id) WHERE o.contract_id=%s AND j.status='POSTED' GROUP BY j.journal_id",(contract,)).fetchall()
            check(len(rows)==4 and all(r[1]==r[2] for r in rows),'four balanced posted journals with successful results')
            check(c.execute('SELECT used_principal,version FROM credit.loan_contract WHERE contract_id=%s',(contract,)).fetchone()==(0,4),'contract principal/version matches four operations')
            # Preserve a usable explicit fixture, not a real FDS override.
            c.execute("UPDATE credit.drawdown_eligibility SET fds='CLEAR',observed_at=clock_timestamp() WHERE member_id=%s",(values['customer']['id'],))
        log=(LOCAL/'demo-server.log').read_text(encoding='utf-8',errors='replace')
        check(all(v not in log for v in [values[n]['password'] for n in ['customer','other','staff']]+[values['pepper']]),'no demo credentials in server log')
        customer.expect(200,'GET',cp+'/finance')
        customer.expect(200,'GET',cp+'/rates')
        customer.expect(200,'GET',cp+'/daily-interest')
        customer.expect(200,'GET',cp+'/features')
        customer.expect(200,'GET',cp+'/transactions')
        customer.expect(200,'GET','/api/credit/operations/'+paid['operationId'])
        customer.expect(200,'GET',cp+'/interest-estimate')
        other.expect(403,'GET',cp+'/finance')
        staff.expect(200,'GET','/api/credit/staff/contracts')
        staff.expect(200,'GET','/api/credit/staff/contracts/'+contract+'/finance')
        for resource in ['invoices','payments','rates']:
            staff.expect(200,'GET','/api/credit/staff/contracts/'+contract+'/'+resource)
        customer.expect(422,'POST',cp+'/payments',{'amount':1,'mode':'GENERAL'},'overpayment')
        customer.expect(200,'POST',cp+'/interest-credit-consent',{'agree':True,'policyVersion':'INTEREST_CREDIT_V1','enabled':True})
        observe(values)
        ext=customer.expect(200,'POST',cp+'/extensions');ep='/api/credit/extensions/'+ext['extension_id']
        ext=staff.expect(200,'POST','/api/credit/staff/extensions/'+ext['extension_id']+'/decision',{'approve':True,'annualRate':.06,'reason':'Educational extension'})
        customer.expect(200,'POST',ep+'/consent',{'agree':True,'conditionsVersion':ext['conditions_version']})
        ec=customer.expect(200,'POST',ep+'/otp')
        customer.expect(200,'POST',ep+'/otp/verify',{'challengeId':ec['challenge_id'],'code':otp_value(ec['challenge_id'])})
        observe(values)
        applied=customer.expect(200,'POST',ep+'/activate',{'challengeId':ec['challenge_id'],'conditionsVersion':ext['conditions_version']})
        check(applied['status']=='APPLIED','HTTP extension requires separate consent and purpose-bound OTP')
        customer.expect(200,'POST',cp+'/closure')
        customer.expect(422,'POST',cp+'/drawdowns',{'amount':1},'after-close-request')
        staff.expect(200,'POST','/api/credit/staff/finance/jobs/run')
        staff.expect(200,'GET','/api/credit/staff/finance/jobs')
        staff.expect(200,'GET','/api/credit/staff/finance/notifications')
        (LOCAL/'phase05-http-results.json').write_text(json.dumps({'passed':len(checks),'failed':0,'checks':checks,'application_id':aid,'contract_id':contract},indent=2),encoding='utf-8')
        print('HTTP_ACCEPTANCE_PASS',len(checks),'checks; synthetic rows preserved; no secrets printed')
    finally:
        if process.poll() is None: process.terminate();process.wait(timeout=15)


if __name__=='__main__':
    try: main()
    except Exception as e:
        label=str(e) if isinstance(e,RuntimeError) else type(e).__name__
        print('HTTP_ACCEPTANCE_FAILED',label);raise SystemExit(1) from None
