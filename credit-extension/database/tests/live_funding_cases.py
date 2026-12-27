"""Credit SQL scenarios with explicitly signed bank-result fixtures. Not an actual bank HTTP test."""
import json,secrets,hmac,hashlib
from uuid import uuid4
from datetime import datetime,timezone
from concurrent.futures import ThreadPoolExecutor
import psycopg

def run(connect,check,result):
    approval_key=secrets.token_bytes(48);result_key=secrets.token_bytes(48)
    with connect('fink_credit_migrator') as c:
        c.execute("INSERT INTO credit_funding_guard.approval_key VALUES('live-credit-test',%s,true)",(approval_key,))
        c.execute("INSERT INTO credit_funding_guard.bank_result_key VALUES('live-bank-test',%s)",(result_key,))
    def q(query,args=(),role='fink_credit_app'):
        with connect(role) as c:return c.execute(query,args).fetchone()[0]
    def deny(name,query,args,code):
        try:q(query,args)
        except psycopg.Error as e:check(name,e.diag.message_primary.startswith(code));return
        raise AssertionError(name)
    def snapshot(subject,account,credential,**changes):
        p={'source':'FINK_LIVE','memberSubject':subject,'memberVerified':True,'contactVersion':'c'*64,'observedAt':datetime.now(timezone.utc).isoformat(),'fds':'CLEAR','explanation':'CLEAR','accounts':[{'accountId':account,'accountState':'ACTIVE','frozen':'CLEAR','credentialVersion':str(credential),'stateVersion':1}]}
        p.update(changes);return json.dumps(p)
    counter=0
    def new():
        nonlocal counter
        counter+=1;subject=870000+counter;account=870000+counter;credential=uuid4()
        actor=q("SELECT credit.resolve_fink_identity('CUSTOMER',%s)",(subject,));staff=q("SELECT credit.resolve_fink_identity('STAFF',880001)")
        s=snapshot(subject,account,credential)
        aid=q("SELECT application_id FROM credit.submit_fink_application(%s,%s,1000000,28,1000000,.06,%s::jsonb,clock_timestamp()+interval '20 seconds')",(actor,account,s))
        q("SELECT application_id FROM credit.review_fink_application(%s,%s,true,1000000,.06,'isolated real-party approval',true,clock_timestamp()+interval '20 seconds',%s::jsonb)",(staff,aid,s))
        with connect() as c:cv,cid=c.execute('SELECT conditions_version,pending_contract_id FROM credit.fink_application_overview WHERE application_id=%s',(aid,)).fetchone()
        q("SELECT credit.fink_accept_consent(%s,%s,%s,'FINK-EDU-CREDIT-2026-01',clock_timestamp()+interval '20 seconds')",(actor,aid,cv))
        challenge=uuid4();q("SELECT challenge_id FROM credit.fink_issue_otp(%s,%s,%s,%s,clock_timestamp()+interval '20 seconds')",(actor,aid,challenge,'a'*64))
        q("SELECT credit.fink_bind_otp_contact(%s,%s,%s,clock_timestamp()+interval '20 seconds')",(actor,challenge,'c'*64))
        q("SELECT credit.fink_otp_delivery(%s,'SENT')",(challenge,));assert q("SELECT credit.fink_verify_otp(%s,%s,%s,%s,clock_timestamp()+interval '20 seconds',false)",(actor,aid,challenge,'a'*64))=='VERIFIED'
        activate="SELECT contract_id FROM credit.activate_live_contract(%s,%s,%s,%s,%s::jsonb,clock_timestamp()+interval '20 seconds')"
        deny('ACTIVATION_CONTACT_CHANGE_'+str(counter),activate,(actor,cid,challenge,cv,snapshot(subject,account,credential,contactVersion='d'*64)),'CREDIT_OTP_REQUIRED')
        assert q(activate,(actor,cid,challenge,cv,s))==cid
        assert q(activate,(actor,cid,challenge,cv,s))==cid
        check('LIVE_ACTIVATION_'+str(counter),q("SELECT status='ACTIVE' AND used_principal=0 AND start_date=(clock_timestamp() AT TIME ZONE 'Asia/Seoul')::date FROM credit.loan_contract WHERE contract_id=%s",(cid,)))
        assert q('SELECT count(*) FROM credit.test_member WHERE member_id=%s',(actor,))==0
        assert q('SELECT count(*) FROM credit.customer_account WHERE member_id=%s',(actor,))==0
        return {'actor':actor,'contract':cid,'subject':subject,'account':account,'credential':credential,'conditions':cv}
    prepare="SELECT intent_id FROM credit.prepare_live_funding(%s,%s,%s,%s,%s,%s::jsonb,clock_timestamp()+interval '20 seconds')"
    def reserve(d,kind,amount,key):
        return q(prepare,(d['actor'],d['contract'],kind,amount,key,snapshot(d['subject'],d['account'],d['credential'])))
    def claim(iid):
        token=uuid4()
        with connect() as c:ids=c.execute('SELECT intent_id FROM credit.claim_live_funding(%s,25)',(token,)).fetchall()
        assert (iid,) in ids
        return token
    def proof(iid,cash=0,borrow=None,paid=None,balance=0):
        with connect() as c:
            p,hash=c.execute('SELECT payload,canonical_hash FROM credit.fink_funding_command WHERE intent_id=%s',(iid,)).fetchone()
        kind=p['kind'];amount=int(p['amount']);borrow=amount if borrow is None and kind=='DRAW' else borrow or 0;paid=amount if paid is None and kind!='DRAW' else paid or 0
        body={k:p[k] for k in ['operationId','contractId','partyId','requestNo','kind']}
        body.update(memberId=int(p['memberId']),accountId=int(p['accountId']),amount=amount,approvalHash=hash,cashUsed=cash,borrowed=borrow,paid=paid,balanceAfter=balance,status='SUCCEEDED' if borrow+paid else 'NO_FUNDS',occurredAt=datetime.now(timezone.utc).isoformat(),legs=[])
        for side,value in [('CREDIT',borrow),('DEBIT',paid)]:
            if value:body['legs'].append({'kind':side,'requestNo':('CI' if side=='CREDIT' else 'CD')+hashlib.sha256(str(iid).encode()).hexdigest()[:28],'txNo':'FX'+uuid4().hex[:28],'amount':value})
        text=json.dumps(body);return text,hmac.digest(result_key,text.encode(),'sha256'),'live-bank-test'
    commit='SELECT credit.commit_live_funding(%s,%s,%s,%s,%s)'
    def book(d,iid,p,reconcile=True):
        if q('SELECT kind FROM credit.fink_funding_intent WHERE intent_id=%s',(iid,))!='AUTO_INTEREST':q('SELECT credit.live_funding_authorized(%s,%s)',(d['actor'],iid))
        token=claim(iid);q("SELECT credit.record_fink_funding(%s,%s,'REMOTE_UNKNOWN',NULL,NULL,NULL)",(token,iid))
        journal=q(commit,(token,iid,*p))
        assert q('SELECT state FROM credit.fink_funding_intent WHERE intent_id=%s',(iid,))=='CREDIT_COMMITTED'
        assert q('SELECT status FROM credit.fink_funding_reservation WHERE intent_id=%s',(iid,))=='CONSUMED'
        if reconcile:q('SELECT credit.reconcile_live_funding(%s,%s,%s,%s,%s)',(claim(iid),iid,*p))
        return journal
    def debt(d,normal=30000,overdue=0):
        return q("INSERT INTO credit.interest_invoice(contract_id,due_date,period_start,period_end,normal_accrued,overdue_accrued,normal_carry_in,overdue_carry_in,normal_due,overdue_due,normal_carry_out,overdue_carry_out,collection_state) SELECT %s,d,d-1,d,%s,%s,0,0,%s,%s,0,0,'READY' FROM(SELECT (clock_timestamp() AT TIME ZONE 'Asia/Seoul')::date d)x RETURNING invoice_id",(d['contract'],normal,overdue,normal,overdue),'fink_credit_migrator')
    def mandate(d,borrow=False):
        mid=uuid4();s=snapshot(d['subject'],d['account'],d['credential'])
        q("SELECT mandate_id FROM credit.prepare_live_mandate(%s,%s,%s,30000,%s::jsonb,clock_timestamp()+interval '20 seconds')",(d['actor'],d['contract'],mid,s))
        q("SELECT credit.live_mandate_status(%s,%s,%s,'ACTIVE')",(d['actor'],d['contract'],mid))
        if borrow:q("SELECT credit.live_borrow_consent(%s,%s,true,clock_timestamp()+interval '20 seconds')",(d['actor'],d['contract']))
        return mid
    d=new();draw=reserve(d,'DRAW',500000,'draw-1');p=proof(draw,borrow=500000,balance=800000);book(d,draw,p)
    assert reserve(d,'DRAW',500000,'draw-1')==draw
    repay=reserve(d,'GENERAL_REPAY',200000,'repay-1');book(d,repay,proof(repay,cash=200000,paid=200000,balance=600000))
    check('CREDIT_PRINCIPAL_NORMAL_SCENARIO',q('SELECT used_principal=300000 AND agreed_limit-used_principal=700000 FROM credit.loan_contract WHERE contract_id=%s',(d['contract'],)))
    deny('DIRECT_LIVE_PRINCIPAL_BLOCKED','UPDATE credit.loan_contract SET used_principal=1,version=version+1,updated_at=clock_timestamp() WHERE contract_id=%s RETURNING contract_id',(d['contract'],),'CREDIT_LIVE_DEPENDENCY_UNAVAILABLE')
    debt(d,20000,10000);repay=reserve(d,'GENERAL_REPAY',100000,'repay-priority');book(d,repay,proof(repay,cash=100000,paid=100000))
    check('GENERAL_REPAY_PRIORITY',q('SELECT overdue_paid=10000 AND normal_paid=20000 AND principal_paid=70000 AND principal_after=230000 FROM credit.fink_booking WHERE intent_id=%s',(repay,)))
    for label,cash,borrow,paid,unpaid in [('A',30000,0,30000,0),('B',10000,0,10000,20000),('C',10000,20000,30000,0)]:
        d=new();debt(d);mandate(d,label=='C');iid=reserve(d,'AUTO_INTEREST',0,'auto-one');book(d,iid,proof(iid,cash=cash,borrow=borrow,paid=paid))
        check('CREDIT_AUTO_'+label,q('SELECT used_principal=%s FROM credit.loan_contract WHERE contract_id=%s',(borrow,d['contract'])) and q('SELECT normal_unpaid+overdue_unpaid=%s FROM credit.invoice_balance WHERE contract_id=%s',(unpaid,d['contract'])))
        assert reserve(d,'AUTO_INTEREST',0,'auto-one')==iid
    d=new();debt(d);mid=mandate(d)
    q('SELECT credit.live_mandate_revocation(%s,%s,%s)',(d['actor'],d['contract'],mid))
    deny('AUTO_REVOKED_NO_RESERVATION',prepare,(d['actor'],d['contract'],'AUTO_INTEREST',0,'revoked',snapshot(d['subject'],d['account'],d['credential'])),'CREDIT_MANDATE_REQUIRED')
    d=new();debt(d);mandate(d);iid=reserve(d,'AUTO_INTEREST',0,'pending')
    deny('GENERAL_AUTO_SAME_DEBT_RESERVED',prepare,(d['actor'],d['contract'],'GENERAL_REPAY',1,'manual',snapshot(d['subject'],d['account'],d['credential'])),'CREDIT_PAYMENT_PENDING')
    token=claim(iid);q("SELECT credit.record_fink_funding(%s,%s,'REMOTE_UNKNOWN',NULL,NULL,NULL)",(token,iid));p=proof(iid,cash=30000,paid=30000)
    deny('BOOKING_WRONG_FENCE',commit,(uuid4(),iid,*p),'CREDIT_FUNDING_LEASE_LOST')
    with connect('fink_credit_migrator') as c:c.execute("UPDATE credit.fink_funding_intent SET lease_until=clock_timestamp()-interval '1 second' WHERE intent_id=%s",(iid,))
    deny('BOOKING_EXPIRED_FENCE',commit,(token,iid,*p),'CREDIT_FUNDING_LEASE_LOST')
    previous=token;token=claim(iid)
    deny('BOOKING_REPLACED_WORKER_FENCE',commit,(previous,iid,*p),'CREDIT_FUNDING_LEASE_LOST')
    with connect('fink_credit_migrator') as c:
        c.execute("CREATE FUNCTION credit.live_test_failure() RETURNS trigger LANGUAGE plpgsql AS $$BEGIN RAISE EXCEPTION 'CREDIT_LIVE_TEST_FAILURE';END $$")
        c.execute("CREATE TRIGGER zzzz_live_test_failure BEFORE UPDATE ON credit.loan_contract FOR EACH ROW EXECUTE FUNCTION credit.live_test_failure()")
    deny('BANK_SUCCESS_LOCAL_FAILURE_ROLLBACK',commit,(token,iid,*p),'CREDIT_LIVE_TEST_FAILURE')
    assert q('SELECT count(*) FROM credit.fink_booking WHERE intent_id=%s',(iid,))==0
    assert q('SELECT count(*) FROM credit.journal WHERE operation_id=%s',(iid,))==0
    assert q('SELECT status FROM credit.fink_funding_reservation WHERE intent_id=%s',(iid,))=='HELD'
    with connect('fink_credit_migrator') as c:c.execute('DROP TRIGGER zzzz_live_test_failure ON credit.loan_contract;DROP FUNCTION credit.live_test_failure()')
    q(commit,(token,iid,*p));check('BANK_SUCCESS_LOCAL_RECOVERY',q('SELECT count(*) FROM credit.fink_booking WHERE intent_id=%s',(iid,))==1)
    new_token=claim(iid);q(commit,(new_token,iid,*p));q('SELECT credit.reconcile_live_funding(%s,%s,%s,%s,%s)',(new_token,iid,*p))
    check('LOST_LOCAL_RESPONSE_REPLAY_NO_DUPLICATE',q('SELECT count(*) FROM credit.journal WHERE operation_id=%s',(iid,))==1)
    def compete(d,kind,amount,prefix):
        def attempt(n):
            try:return reserve(d,kind,amount,prefix+str(n))
            except psycopg.Error as e:
                assert e.diag.message_primary in ('CREDIT_FUNDING_CAPACITY_EXCEEDED','CREDIT_PAYMENT_PENDING')
                return None
        with ThreadPoolExecutor(max_workers=2) as pool:return list(pool.map(attempt,range(2)))
    d=new();ids=compete(d,'DRAW',600000,'race-cap-');assert sum(i is not None for i in ids)==1
    winner=next(i for i in ids if i is not None);book(d,winner,proof(winner,borrow=600000,balance=600000));check('CONCURRENT_LIVE_DRAW_CAPACITY',q('SELECT used_principal FROM credit.loan_contract WHERE contract_id=%s',(d['contract'],))==600000)
    ids=compete(d,'GENERAL_REPAY',600000,'race-repay-');assert sum(i is not None for i in ids)==1
    winner=next(i for i in ids if i is not None);book(d,winner,proof(winner,cash=600000,paid=600000));check('CONCURRENT_LIVE_REPAY_NO_NEGATIVE',q("SELECT used_principal=0 AND status='ACTIVE' FROM credit.loan_contract WHERE contract_id=%s",(d['contract'],)))
    d=new();ids=compete(d,'DRAW',200000,'race-within-');assert all(ids)
    for j,i in enumerate(ids):book(d,i,proof(i,borrow=200000,balance=(j+1)*200000))
    check('CONCURRENT_LIVE_DRAWS_WITHIN_LIMIT',q('SELECT used_principal FROM credit.loan_contract WHERE contract_id=%s',(d['contract'],))==400000)
    d=new();old_mandate=mandate(d)
    s=snapshot(d['subject'],d['account'],d['credential']);eid=q("SELECT extension_id FROM credit.request_live_extension(%s,%s,%s::jsonb,clock_timestamp()+interval '20 seconds')",(d['actor'],d['contract'],s))
    staff=q("SELECT credit.resolve_fink_identity('STAFF',880001)")
    decision="SELECT conditions_version FROM credit.decide_live_extension(%s,%s,true,.05,'isolated extension',%s,clock_timestamp()+interval '20 seconds')"
    deny('EXTENSION_STAFF_PERMISSION',decision,(staff,eid,False),'CREDIT_FORBIDDEN');cv=q(decision,(staff,eid,True))
    consent="SELECT credit.consent_live_extension(%s,%s,%s,clock_timestamp()+interval '20 seconds')"
    deny('EXTENSION_WRONG_CONDITIONS',consent,(d['actor'],eid,uuid4()),'CREDIT_TERMS_CHANGED');q(consent,(d['actor'],eid,cv))
    challenge=uuid4();q("SELECT credit.issue_live_extension_otp(%s,%s,%s,%s,%s::jsonb,clock_timestamp()+interval '20 seconds')",(d['actor'],eid,challenge,'b'*64,s))
    q("SELECT credit.live_extension_delivery(%s,'SENT')",(challenge,))
    verify="SELECT credit.verify_live_extension_otp(%s,%s,%s,%s,%s::jsonb,clock_timestamp()+interval '20 seconds')"
    assert q(verify,(d['actor'],eid,challenge,'a'*64,s))=='OTP_INVALID'
    assert q(verify,(d['actor'],eid,challenge,'b'*64,s))=='VERIFIED'
    apply="SELECT extension_id FROM credit.apply_live_extension(%s,%s,%s,%s,%s::jsonb,clock_timestamp()+interval '20 seconds')"
    deny('EXTENSION_CONTACT_CHANGED',apply,(d['actor'],eid,cv,challenge,snapshot(d['subject'],d['account'],d['credential'],contactVersion='d'*64)),'CREDIT_OTP_REQUIRED')
    q(apply,(d['actor'],eid,cv,challenge,s));q(apply,(d['actor'],eid,cv,challenge,s))
    check('LIVE_EXTENSION_APPLIED_ONCE',q("SELECT count(*) FROM credit.contract_rate_history WHERE contract_id=%s AND reason LIKE 'Approved FINK extension %%'",(d['contract'],))==1)
    check('EXTENSION_MANDATE_RECONFIRM_REQUIRED',q('SELECT state FROM credit.fink_debit_mandate WHERE mandate_id=%s',(old_mandate,))=='REVOKED')
    assert q(verify,(d['actor'],eid,challenge,'b'*64,s))=='OTP_USED'
    def age_fixture(d,days):
        # Explicit historical fixture, not a customer API or an allowed operational date rewrite.
        with connect('fink_credit_migrator') as c:
            today,t=c.execute("SELECT (clock_timestamp() AT TIME ZONE 'Asia/Seoul')::date,clock_timestamp()").fetchone()
            from datetime import timedelta
            start=today-timedelta(days=days)
            maturity=c.execute("SELECT (%s::date+interval '1 year')::date",(start,)).fetchone()[0]
            c.execute("INSERT INTO credit_funding_guard.contract_write(contract_id,before_state,after_state) SELECT contract_id,to_jsonb(c),to_jsonb(c)||jsonb_build_object('start_date',%s::date,'maturity_date',%s::date,'version',version+1,'updated_at',%s::timestamptz) FROM credit.loan_contract c WHERE contract_id=%s",(start,maturity,t,d['contract']))
            c.execute('UPDATE credit.loan_contract SET start_date=%s,maturity_date=%s,version=version+1,updated_at=%s WHERE contract_id=%s',(start,maturity,t,d['contract']))
            c.execute("INSERT INTO credit.contract_rate_history(contract_id,effective_date,annual_rate,source,reason) VALUES(%s,%s,.06,'LEGACY_TOTAL','Explicit isolated historical fixture')",(d['contract'],start))
        return today,start,maturity
    d=new();today,start,maturity=age_fixture(d,367)
    with connect() as c:c.execute("SELECT credit.record_daily_interest(%s,g::date,0) FROM generate_series(%s::timestamp,(%s::date-1)::timestamp,interval '1 day') g",(d['contract'],start,today))
    with connect('fink_credit_migrator') as c:
        # Billing uses the existing finalizer, in chronological order; zero-principal historical fixture.
        days=c.execute("SELECT g::date FROM generate_series(%s::timestamp,%s::timestamp,interval '1 day')g WHERE extract(day FROM g)=28 AND g::date>%s OR g::date=%s::date+1 ORDER BY g",(start,today,start,maturity)).fetchall()
    for (day,) in days:q('SELECT invoice_id FROM credit.finalize_interest_invoice(%s,%s)',(d['contract'],day))
    deny('LIVE_MATURITY_DRAW_BLOCKED',prepare,(d['actor'],d['contract'],'DRAW',1,'matured',snapshot(d['subject'],d['account'],d['credential'])),'CREDIT_DRAWDOWN_RESTRICTED')
    check('LIVE_MATURITY_INTEREST_KIND',q("SELECT interest_kind='NORMAL' AND annual_rate=.06 FROM credit.daily_interest WHERE contract_id=%s AND business_date=%s",(d['contract'],maturity)) and q("SELECT interest_kind='OVERDUE_PRINCIPAL' AND annual_rate=.09 FROM credit.daily_interest WHERE contract_id=%s AND business_date=%s+1",(d['contract'],maturity)))
    d=new();today,start,maturity=age_fixture(d,1)
    with connect('fink_credit_migrator') as c:c.execute("INSERT INTO credit.contract_closure(contract_id,requested_date,status) VALUES(%s,%s,'REQUESTED')",(d['contract'],start))
    deny('CLOSURE_BEFORE_FINAL_ACCRUAL_BLOCKED','SELECT credit.complete_live_closure(%s)',(d['contract'],),'CREDIT_BILLING_BLOCKED')
    q('SELECT amount FROM credit.record_daily_interest(%s,%s,0)',(d['contract'],start));q('SELECT invoice_id FROM credit.finalize_interest_invoice(%s,%s)',(d['contract'],today))
    q('SELECT credit.complete_live_closure(%s)',(d['contract'],));q('SELECT credit.complete_live_closure(%s)',(d['contract'],))
    check('LIVE_FINAL_CLOSURE',q("SELECT status='CLOSED' AND used_principal=0 FROM credit.loan_contract WHERE contract_id=%s",(d['contract'],)))
    d=new();iid=reserve(d,'DRAW',100,'review-recovery');q('SELECT credit.live_funding_authorized(%s,%s)',(d['actor'],iid));token=claim(iid)
    q("SELECT credit.record_fink_funding(%s,%s,'REMOTE_UNKNOWN',NULL,NULL,NULL)",(token,iid));p=proof(iid,borrow=100,balance=100)
    with connect('fink_credit_migrator') as c:c.execute("UPDATE credit.fink_funding_intent SET attempts=3,lease_until=clock_timestamp()-interval '1 second' WHERE intent_id=%s",(iid,))
    with connect() as c:c.execute('SELECT intent_id FROM credit.claim_live_funding(%s,25)',(uuid4(),)).fetchall()
    assert q('SELECT state FROM credit.fink_funding_intent WHERE intent_id=%s',(iid,))=='REVIEW_REQUIRED'
    recover="SELECT credit.recover_confirmed_live_funding(%s,%s,%s,clock_timestamp()+interval '20 seconds','isolated signed bank confirmation',%s,%s,%s)"
    deny('CONFIRMED_RECOVERY_STAFF_PERMISSION',recover,(staff,iid,False,*p),'CREDIT_FORBIDDEN')
    deny('CONFIRMED_RECOVERY_SIGNATURE_REQUIRED',recover,(staff,iid,True,p[0],b'0'*32,p[2]),'CREDIT_BANK_RECEIPT_UNTRUSTED')
    check('FAILED_RECOVERY_METADATA_ROLLBACK',q('SELECT state FROM credit.fink_funding_intent WHERE intent_id=%s',(iid,))=='REVIEW_REQUIRED')
    q(recover,(staff,iid,True,*p));q(recover,(staff,iid,True,*p))
    check('CONFIRMED_REVIEW_RECOVERY_ONCE',q('SELECT used_principal FROM credit.loan_contract WHERE contract_id=%s',(d['contract'],))==100 and q('SELECT count(*) FROM credit.journal WHERE operation_id=%s',(iid,))==1)
    result['live_credit_scope']='ACTUAL_CREDIT_PG;ACTUAL_ACTIVATION_RESERVATION_BOOKING;SIGNED_BANK_RESULT_FIXTURES_NOT_BANK_HTTP'

    if q("SELECT EXISTS(SELECT 1 FROM pg_proc p JOIN pg_namespace n ON n.oid=p.pronamespace WHERE n.nspname='credit' AND p.proname='analysis_snapshot_before_fink')"):
        job=q("SELECT job_id FROM credit.create_analysis(%s,%s,(clock_timestamp() AT TIME ZONE 'Asia/Seoul')::date,'fink-analysis-source')",(d['actor'],d['contract']))
        check('FINK_ANALYSIS_COMMON_PARTY',q('SELECT member_id FROM credit.analysis_job WHERE job_id=%s',(job,))==d['actor'])
        check('FINK_ANALYSIS_ACTUAL_DRAW_COUNT',q("SELECT (snapshot->'records'->-1->>'draw_count')::integer FROM credit.analysis_job WHERE job_id=%s",(job,))==1)
        check('FINK_ANALYSIS_UNKNOWN_CASH_NOT_ZERO',q("SELECT snapshot->'records'->-1->'cash_in'='null'::jsonb AND snapshot->'context'->>'data_sufficiency_reason'='INSUFFICIENT_HISTORY' FROM credit.analysis_job WHERE job_id=%s",(job,)))
        deny('FINK_ANALYSIS_OTHER_OWNER',"SELECT job_id FROM credit.create_analysis(%s,%s,(clock_timestamp() AT TIME ZONE 'Asia/Seoul')::date,'other-owner')",(staff,d['contract']),'CREDIT_FORBIDDEN')
