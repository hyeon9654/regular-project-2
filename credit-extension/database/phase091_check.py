"""Focused acceptance checks. Preserve current session and all existing processes/data."""
import os,json,time,hashlib,socket,urllib.request
from datetime import datetime
from zoneinfo import ZoneInfo
from uuid import uuid4
import demo
import http_demo_check as http
from pg_runtime import connection,LOCAL
from analysis_demo import environment

def existing_state():
    values=demo.load()
    with connection() as c:
        c.execute('SET TRANSACTION ISOLATION LEVEL REPEATABLE READ READ ONLY')
        rows=c.execute('SELECT contract_id,status,agreed_limit,used_principal,agreed_limit-used_principal FROM credit.loan_contract WHERE member_id=%s ORDER BY contract_id',(values['customer']['id'],)).fetchall()
        ledger=[]
        for row in rows:
            lines=c.execute("SELECT j.journal_id,j.status,l.ledger_account_id,l.debit,l.credit FROM credit.journal j JOIN credit.journal_line l USING(journal_id) WHERE l.ledger_account_id IN (SELECT principal_ledger_account_id FROM credit.loan_contract WHERE contract_id=%s UNION SELECT deposit_ledger_account_id FROM credit.contract_payout WHERE contract_id=%s) ORDER BY j.journal_id,l.ledger_account_id,l.debit,l.credit",(row[0],row[0])).fetchall()
            ledger.extend(lines)
    fingerprint=hashlib.sha256(json.dumps([rows,ledger],default=str).encode()).hexdigest()
    return fingerprint,[{'contract_id':str(r[0]),'status':r[1],'limit':str(r[2]),'principal':str(r[3]),'available':str(r[4])} for r in rows]

def main():
    original_file=demo.DEMO_FILE;original_hash=hashlib.sha256(original_file.read_bytes()).hexdigest()
    before,current=existing_state();print('CURRENT_CONTRACT_READ_ONLY',json.dumps(current))
    report={'status':'IN_PROGRESS','original_contracts':current,'checks':[],'current_session_preserved':False}
    path=LOCAL/'phase091-results.json'
    path.write_text(json.dumps(report,indent=2),encoding='utf-8')
    with socket.socket() as probe:probe.bind(('127.0.0.1',18081))
    process=None
    try:
        demo.DEMO_FILE=LOCAL/('phase091-session-'+str(uuid4())+'.dpapi')
        demo.setup();values=demo.load();demo.observe(values)
        os.environ.update(environment());os.environ['CREDIT_API_PORT']='18081';os.environ['CREDIT_FINANCE_SCHEDULER_ENABLED']='false'
        process=demo.launch(values);http.base='http://127.0.0.1:18081'
        for _ in range(150):
            if process.poll() is not None:raise RuntimeError('OWNED_API_START_FAILED')
            try:urllib.request.urlopen(http.base+'/health',timeout=1);break
            except Exception:time.sleep(.2)
        else:raise RuntimeError('OWNED_API_START_TIMEOUT')
        customer,staff,other=[http.Client(n,values) for n in ['customer','staff','other']]
        for client in [customer,staff,other]:client.csrf=client.expect(200,'GET','/api/credit/auth')['csrfToken']
        app=customer.expect(200,'POST','/api/credit/applications',{'requestedLimit':500000,'paymentDay':10})['application_id']
        staff.expect(200,'POST',f'/api/credit/staff/applications/{app}/decision',{'approve':True,'approvedLimit':500000,'annualRate':.05,'reason':'PHASE09 isolated acceptance'})
        cv=customer.expect(200,'GET',f'/api/credit/applications/{app}/conditions')['conditions_version']
        terms=customer.expect(200,'GET','/api/credit/terms')[0]['terms_version']
        customer.expect(200,'POST',f'/api/credit/applications/{app}/consent',{'agree':True,'conditionsVersion':cv,'termsVersion':terms})
        issued=customer.expect(200,'POST',f'/api/credit/applications/{app}/otp',{})['challenge_id']
        customer.expect(200,'POST',f'/api/credit/applications/{app}/otp/verify',{'challengeId':issued,'code':demo.otp_value(issued)})
        cid=customer.expect(200,'POST',f'/api/credit/applications/{app}/activate',{'challengeId':issued,'conditionsVersion':cv})['contract_id'];p=f'/api/credit/contracts/{cid}'
        demo.observe(values)
        customer.expect(200,'POST',p+'/drawdowns',{'amount':500000},'phase091-draw')
        preview=customer.expect(200,'POST',p+'/payment-preview',{'amount':200000,'mode':'GENERAL'})
        customer.expect(200,'POST',p+'/payments',{'amount':200000,'mode':'GENERAL'},'phase091-pay')
        status=customer.expect(200,'GET',p+'/finance')
        http.check(int(status['used_principal'])==300000 and int(status['available_limit'])==200000,'PRINCIPAL_AND_LIMIT_RESTORED')
        customer.expect(200,'POST',p+'/payments',{'amount':200000,'mode':'GENERAL'},'phase091-pay')
        # Fresh client simulates loss of in-memory UI state while the known request key is retained.
        refreshed=http.Client('customer',values);refreshed.csrf=refreshed.expect(200,'GET','/api/credit/auth')['csrfToken']
        refreshed.expect(200,'POST',p+'/payments',{'amount':200000,'mode':'GENERAL'},'phase091-pay')
        after_replay=refreshed.expect(200,'GET',p+'/finance');http.check(int(after_replay['used_principal'])==300000,'KNOWN_KEY_SURVIVES_NEW_CLIENT')
        for suffix in ['invoices','payments','transactions','rates','daily-interest']:
            customer.expect(200,'GET',p+'/'+suffix)
        asof=datetime.now(ZoneInfo('Asia/Seoul')).date().isoformat()
        analysis=customer.expect(200,'POST',p+'/analyses',{'asOf':asof},'phase091-analysis')
        http.check(analysis['status']=='SUCCEEDED' and analysis['result']['band']=='INSUFFICIENT' and analysis['result']['score'] is None,'ACTUAL_ANALYSIS_SHORT_HISTORY_NOT_ZERO')
        customer.expect(200,'GET',p+'/report');customer.expect(200,'GET',p+'/analyses')
        other.expect(403,'GET',p+'/finance');customer.expect(403,'GET','/api/credit/staff/applications')
        report.update(status='PASS',test_contract=cid,principal_after=300000,available_after=200000,preview=preview,checks=http.checks)
    except Exception as exc:
        report.update(status='FAIL',error_type=type(exc).__name__,checks=http.checks)
        raise
    finally:
        if process is not None and process.poll() is None:process.terminate();process.wait(timeout=15)
        demo.DEMO_FILE=original_file
        after,_=existing_state();report['current_session_preserved']=hashlib.sha256(original_file.read_bytes()).hexdigest()==original_hash;report['original_financial_state_unchanged']=before==after
        path.write_text(json.dumps(report,default=str,indent=2),encoding='utf-8')
        print('PHASE091_RESULT',report['status'],'checks',len(http.checks),'original_session_preserved',report['current_session_preserved'],'original_finance_unchanged',before==after)

if __name__=='__main__':
    try:main()
    except Exception as exc:raise SystemExit('PHASE091_FAILED '+type(exc).__name__+'; safe result in .local/phase091-results.json') from None
