"""Real dedicated PG -> Spring -> FastAPI -> PG acceptance. Secret-free test output."""
import os,time,json,urllib.request,urllib.error
from datetime import timedelta
from uuid import uuid4
from pg_runtime import connection,LOCAL
from demo import setup,load,observe,launch
from analysis_demo import environment,launch_ai
import http_demo_check as financial

def fixture(values,who='customer',days=89):
    cid,account,principal,deposit=[uuid4() for _ in range(4)]
    with connection('credit_owner') as c:
        today=c.execute("SELECT (clock_timestamp() AT TIME ZONE 'Asia/Seoul')::date").fetchone()[0];start=today-timedelta(days=days)
        c.execute("INSERT INTO credit.customer_account(account_id,member_id,account_no,account_kind) VALUES(%s,%s,%s,'CASH')",(account,values[who]['id'],'CRTEST-'+account.hex))
        c.execute("INSERT INTO credit.ledger_account(ledger_account_id,code,account_class,normal_side) VALUES(%s,%s,'ASSET','DEBIT')",(principal,'ANALYSIS-'+principal.hex))
        c.execute("INSERT INTO credit.ledger_account(ledger_account_id,code,customer_account_id,account_class,normal_side) VALUES(%s,%s,%s,'LIABILITY','CREDIT')",(deposit,'ANALYSIS-'+deposit.hex,account))
        c.execute("INSERT INTO credit.loan_contract(contract_id,member_id,principal_ledger_account_id,agreed_limit,status,start_date,maturity_date,annual_rate,payment_day,created_at,updated_at) VALUES(%s,%s,%s,1000000,'ACTIVE',%s,(%s::date+interval '1 year')::date,.05,15,%s::date::timestamp AT TIME ZONE 'Asia/Seoul',clock_timestamp())",(cid,values[who]['id'],principal,start,start,start))
        c.execute('INSERT INTO credit.contract_payout VALUES(%s,%s,%s)',(cid,account,deposit))
        # Genuine immutable engine operations today, not amount-derived event counts.
        for amount,key in [(10,'analysis-first'),(20,'analysis-second')]:
            op=c.execute('SELECT operation_id FROM credit.reserve_drawdown(%s,%s,%s,%s)',(values[who]['id'],cid,amount,key)).fetchone()[0]
            c.execute('SELECT * FROM credit.execute_drawdown(%s)',(op,))
    return str(cid),today

def wait(base,process):
    for _ in range(200):
        if process.poll() is not None:raise RuntimeError('Owned test process exited')
        try:urllib.request.urlopen(base+'/health',timeout=1);return
        except (urllib.error.URLError,TimeoutError):time.sleep(.1)
    raise RuntimeError('Owned test process not ready')

def main():
    setup(new=True);values=load();cid,today=fixture(values);new_cid,_=fixture(values,'other',0)
    os.environ.update(environment());observe(values)
    ai=launch_ai(dict(os.environ));api=None
    try:
        wait('http://127.0.0.1:18000',ai);api=launch(values);wait('http://127.0.0.1:18080',api)
        financial.base='http://127.0.0.1:18080'
        customer,other,staff=[financial.Client(n,values) for n in ['customer','other','staff']]
        for client in [customer,other,staff]:client.csrf=client.expect(200,'GET','/api/credit/auth')['csrfToken']
        path='/api/credit/contracts/'+cid
        r=customer.expect(200,'POST',path+'/analyses',{'asOf':today.isoformat()},'real-analysis')
        assert r['status']=='SUCCEEDED';result=r['result'];f=result['features']
        assert f['observed_days']==90 and f['principal']==30 and f['draw_count']==2 and f['draw_total']==30 and f['mean_draw']==15
        assert f['cash_in']==0 and result['report']['daily'][-1]['gross_cash_in']==30
        assert result['score'] is not None and result['model_version']=='synthetic-cashflow-v1'
        duplicate=customer.expect(200,'POST',path+'/analyses',{'asOf':today.isoformat()},'real-analysis')
        assert duplicate['job_id']==r['job_id'] and duplicate['attempts']==1
        old=customer.expect(200,'POST',path+'/analyses',{'asOf':(today-timedelta(days=1)).isoformat()},'past-analysis')
        assert old['result']['features']['principal']==0 and old['result']['features']['draw_count']==0
        assert customer.expect(200,'GET',path+'/analysis/latest')['latest_success']['as_of']==today.isoformat()
        customer.expect(409,'POST',path+'/analyses',{'asOf':(today-timedelta(days=1)).isoformat()},'real-analysis')
        other.expect(403,'POST',path+'/analyses',{'asOf':today.isoformat()},'other-analysis')
        other.expect(403,'GET','/api/credit/analyses/'+r['job_id'])
        customer.expect(403,'GET','/api/credit/staff/analyses')
        customer.expect(403,'POST','/api/credit/analysis-worker/jobs/'+r['job_id']+'/claim',{})
        staff.expect(200,'GET','/api/credit/staff/contracts/'+cid+'/analyses')
        grouped=staff.expect(200,'GET','/api/credit/staff/analyses?band='+result['band'])
        assert any(r['contract_id']==cid for r in grouped)
        staff.expect(200,'GET','/api/credit/staff/analysis/model')
        customer.expect(200,'GET',path+'/report');customer.expect(200,'GET',path+'/analyses')
        short=other.expect(200,'POST','/api/credit/contracts/'+new_cid+'/analyses',{'asOf':today.isoformat()},'short-history')
        assert short['result']['band']=='INSUFFICIENT' and short['result']['score'] is None and short['result']['observed_days']==1
        with connection() as c:
            assert c.execute('SELECT count(*) FROM credit.analysis_job WHERE member_id=%s AND request_key=%s',(values['customer']['id'],'real-analysis')).fetchone()==(1,)
        worker=financial.Client('analysis-worker',{'analysis-worker':{'password':os.environ['CREDIT_ANALYSIS_WORKER_PASSWORD']}})
        worker.csrf=worker.expect(200,'GET','/api/credit/auth')['csrfToken']
        worker.expect(403,'GET','/api/credit/contracts')
        with connection('credit_owner') as c:
            pending=c.execute('SELECT job_id FROM credit.create_analysis(%s,%s,%s,%s)',(values['customer']['id'],cid,today,'worker-callback')).fetchone()[0]
        callback='/api/credit/analysis-worker/jobs/'+str(pending)
        claimed=worker.expect(200,'POST',callback+'/claim',{})
        request=urllib.request.Request('http://127.0.0.1:18000/v1/analyze',data=json.dumps(claimed['snapshot']).encode(),headers={'Content-Type':'application/json','Authorization':'Bearer '+os.environ['CREDIT_AI_SERVICE_TOKEN']})
        with urllib.request.urlopen(request,timeout=10) as response:answer=json.load(response)
        worker.expect(200,'POST',callback+'/complete',{'leaseToken':claimed['lease_token'],'result':answer})
        assert customer.expect(200,'GET','/api/credit/analyses/'+str(pending))['result']['analysis_id']==str(pending)
        assert not worker.expect(200,'POST',callback+'/claim',{})['claimed']
        ai.terminate();ai.wait(timeout=15)
        failed=customer.expect(200,'POST',path+'/analyses',{'asOf':today.isoformat()},'service-down')
        assert failed['status']=='FAILED' and failed['result'] is None
        observe(values)
        draw=customer.expect(200,'POST',path+'/drawdowns',{'amount':1},'finance-independent')
        assert draw['principalAfter']==31
        latest=customer.expect(200,'GET',path+'/analysis/latest')
        assert latest['latest_request']['status']=='FAILED' and latest['latest_success'] is not None
        ai=launch_ai(dict(os.environ));wait('http://127.0.0.1:18000',ai)
        # Isolated confirmed-unpaid invoice fixture for read-side delinquency interpretation.
        with connection('credit_owner') as c:
            c.execute("INSERT INTO credit.interest_invoice(contract_id,due_date,period_start,period_end,normal_accrued,overdue_accrued,normal_carry_in,overdue_carry_in,normal_due,overdue_due,normal_carry_out,overdue_carry_out,collection_state) VALUES(%s,%s,%s,%s,1,0,0,0,1,0,0,0,'READY')",(cid,today-timedelta(days=1),today-timedelta(days=2),today-timedelta(days=1)))
        recovered=customer.expect(200,'POST','/api/credit/analyses/'+failed['job_id']+'/retry',{})
        assert recovered['status']=='SUCCEEDED' and recovered['attempts']==2 and recovered['result']['band']!='CURRENT_OVERDUE'
        delinquent=customer.expect(200,'POST',path+'/analyses',{'asOf':today.isoformat()},'current-overdue')
        assert delinquent['result']['band']=='CURRENT_OVERDUE' and delinquent['result']['score'] is None
        with connection() as c:assert c.execute('SELECT status FROM credit.analysis_job WHERE job_id=%s',(r['job_id'],)).fetchone()==('SUCCEEDED',)
        (LOCAL/'phase067-http-results.json').write_text(json.dumps({'status':'PASS','http_checks':len(financial.checks),
            'proofs':['REAL_PG_SOURCE','ACTUAL_TRANSACTION_COUNTS','ASOF_NO_FUTURE','RESULT_PERSISTED','IDEMPOTENT','ROLE_OWNER_SCOPE','WORKER_CALLBACK_HTTP','CURRENT_OVERDUE_ABSTENTION','SHORT_HISTORY_ABSTENTION','FROZEN_SNAPSHOT_RECOVERY','AI_OUTAGE_FINANCE_INDEPENDENT'],'contract_id':cid}),encoding='utf-8')
        print('ANALYSIS_HTTP_PASS',len(financial.checks),'checks; real PG/Spring/FastAPI; Redis NOT_TESTED')
    finally:
        for p in [api,ai]:
            if p is not None and p.poll() is None:p.terminate();p.wait(timeout=15)

if __name__=='__main__':
    try:main()
    except Exception as e:raise SystemExit('ANALYSIS_HTTP_FAILED '+type(e).__name__+' (details withheld)') from None
