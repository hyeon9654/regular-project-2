"""OTP and funding-metadata tests only. No real SMS, bank, developer DB or shared Redis."""
import json
from uuid import uuid4
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
import psycopg
import phase094b_full_check as harness

def extra(connect,check,result):
    def value(q,p=(),role='fink_credit_app'):
        with connect(role) as c:return c.execute(q,p).fetchone()[0]
    def deny(name,q,p,code):
        try:value(q,p)
        except psycopg.Error as e:check(name,e.diag.message_primary.startswith(code));return
        raise AssertionError(name)
    with connect() as c:
        row=c.execute('SELECT application_id,member_id,conditions_version,pending_contract_id FROM credit.fink_application_overview WHERE platform_subject=7001').fetchone()
    aid,actor,cv,cid=row;other=value("SELECT credit.resolve_fink_identity('CUSTOMER',7999)");terms='FINK-EDU-CREDIT-2026-01'
    consent="SELECT credit.fink_accept_consent(%s,%s,%s,%s,clock_timestamp()+interval '20 seconds')"
    deny('OTP_CONSENT_OWNER',consent,(other,aid,cv,terms),'CREDIT_FORBIDDEN')
    deny('OTP_CONSENT_VERSION',consent,(actor,aid,uuid4(),terms),'CREDIT_TERMS_CHANGED')
    value(consent,(actor,aid,cv,terms));value(consent,(actor,aid,cv,terms));check('OTP_CONSENT_IDEMPOTENT',True)
    issue="SELECT challenge_id FROM credit.fink_issue_otp(%s,%s,%s,%s,clock_timestamp()+interval '20 seconds')"
    verify="SELECT credit.fink_verify_otp(%s,%s,%s,%s,clock_timestamp()+interval '20 seconds',%s)"
    first=uuid4();value(issue,(actor,aid,first,'a'*64))
    check('OTP_NOT_SENT_CANNOT_VERIFY',value(verify,(actor,aid,first,'a'*64,False))=='OTP_REQUIRED')
    deny('OTP_RESEND_LIMIT',issue,(actor,aid,uuid4(),'b'*64),'CREDIT_OTP_RESEND_LIMIT')
    value('SELECT credit.fink_otp_delivery(%s,%s)',(first,'SENT'))
    for _ in range(5):assert value(verify,(actor,aid,first,'b'*64,False))=='OTP_INVALID'
    check('OTP_FIVE_FAILURES_LOCK',value(verify,(actor,aid,first,'a'*64,False))=='OTP_LOCKED')
    with connect('fink_credit_migrator') as c:c.execute("UPDATE credit.fink_otp SET issued_at=x.t-interval '6 minutes',expires_at=x.t-interval '1 minute' FROM(SELECT clock_timestamp() AS t)x WHERE challenge_id=%s",(first,))
    check('OTP_EXPIRED',value(verify,(actor,aid,first,'a'*64,False))=='OTP_EXPIRED')
    second=uuid4();value(issue,(actor,aid,second,'b'*64));value('SELECT credit.fink_otp_delivery(%s,%s)',(second,'SENT'))
    check('OTP_WRONG_MEMBER',value(verify,(other,aid,second,'b'*64,False))=='FORBIDDEN')
    check('OTP_VERIFIED',value(verify,(actor,aid,second,'b'*64,False))=='VERIFIED')
    check('OTP_CONSUMED_ONCE',value(verify,(actor,aid,second,None,True))=='CONSUMED' and value(verify,(actor,aid,second,None,True))=='OTP_USED')
    reserve="SELECT intent_id FROM credit.reserve_fink_funding(%s,%s,'DRAW',100,7,'new-funding',clock_timestamp(),true,clock_timestamp()+interval '20 seconds')"
    deny('FUNDING_PENDING_CONTRACT_CANNOT_RESERVE',reserve,(actor,cid),'CREDIT_CONTRACT_NOT_ACTIVE')
    # Privileged fixture seeds metadata ONLY to exercise leases; this is not a valid/live withdrawal.
    with connect('fink_credit_migrator') as c:
        intent=c.execute("INSERT INTO credit.fink_funding_intent(identity_id,contract_id,kind,request_key,amount,external_account_id) VALUES(%s,%s,'DRAW','lease-fixture',100,7) RETURNING intent_id",(actor,cid)).fetchone()[0]
        c.execute("INSERT INTO credit.fink_funding_reservation(intent_id,contract_id,kind,amount) VALUES(%s,%s,'DRAW',100)",(intent,cid))
    number=value('SELECT request_no FROM credit.fink_funding_intent WHERE intent_id=%s',(intent,));check('FUNDING_DURABLE_30_CHAR_NUMBER',len(number)==30)
    replay="SELECT request_no FROM credit.reserve_fink_funding(%s,%s,'DRAW',%s,7,'lease-fixture',clock_timestamp(),true,clock_timestamp()+interval '20 seconds')"
    check('FUNDING_REPLAY_SAME_NUMBER',value(replay,(actor,cid,100))==number)
    deny('FUNDING_REPLAY_CONFLICT',replay,(actor,cid,101),'CREDIT_IDEMPOTENCY_CONFLICT')
    tokens=[uuid4(),uuid4()]
    def claim(tok):
        with connect() as c:return c.execute('SELECT intent_id FROM credit.claim_fink_funding(%s,1)',(tok,)).fetchall()
    with ThreadPoolExecutor(max_workers=2) as pool:claims=list(pool.map(claim,tokens))
    check('FUNDING_CONCURRENT_CLAIM_ONCE',sum(map(len,claims))==1);token=tokens[0 if claims[0] else 1]
    record='SELECT credit.record_fink_funding(%s,%s,%s,%s,%s,%s)'
    deny('FUNDING_NULL_LEASE_REJECTED',record,(None,intent,'REMOTE_UNKNOWN',None,None,None),'CREDIT_FUNDING_LEASE_LOST')
    value(record,(token,intent,'REMOTE_UNKNOWN',None,None,None))
    with connect('fink_credit_migrator') as c:c.execute("UPDATE credit.fink_funding_intent SET lease_until=clock_timestamp()-interval '1 second' WHERE intent_id=%s",(intent,))
    new=uuid4();claim(new)
    deny('FUNDING_STALE_WORKER_FENCED',record,(token,intent,'REMOTE_CONFIRMED','mock-bank',None,None),'CREDIT_FUNDING_LEASE_LOST')
    value(record,(new,intent,'REMOTE_CONFIRMED','mock-bank',None,None))
    deny('FUNDING_NO_JOURNAL_NO_LOCAL_SUCCESS',record,(new,intent,'CREDIT_COMMITTED','mock-bank',None,None),'CREDIT_LEDGER_INTEGRITY_FAILURE')
    with connect('fink_credit_migrator') as c:c.execute("UPDATE credit.fink_funding_intent SET attempts=3,lease_until=clock_timestamp()-interval '1 second' WHERE intent_id=%s",(intent,))
    claim(uuid4());check('FUNDING_CRASH_LIMIT_REVIEW',value('SELECT state FROM credit.fink_funding_intent WHERE intent_id=%s',(intent,))=='REVIEW_REQUIRED')
    check('FUNDING_UNCERTAINTY_RETAINS_RESERVATION',value('SELECT status FROM credit.fink_funding_reservation WHERE intent_id=%s',(intent,))=='HELD')
    result['new_scope']='OTP_SQL_LIFECYCLE;FUNDING_METADATA_FENCING_ONLY;NO_SMS;NO_REAL_BANK;NO_ACTIVATION'

if __name__=='__main__':
    harness.RESULT=harness.LOCAL/'phase094cd-results.json'
    try:harness.main(max_version=21,extra=extra,include_http=False)
    except Exception as e:raise SystemExit('PHASE094CD_FAILED '+type(e).__name__+'; see ignored result') from None
