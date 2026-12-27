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
    second=uuid4();value(issue,(actor,aid,second,'b'*64))
    bind="SELECT credit.fink_bind_otp_contact(%s,%s,%s,clock_timestamp()+interval '20 seconds')"
    deny('OTP_CONTACT_OTHER_MEMBER',bind,(other,second,'c'*64),'CREDIT_OTP_CONTACT_IMMUTABLE')
    value(bind,(actor,second,'c'*64));check('OTP_CONTACT_BOUND',value('SELECT contact_version FROM credit.fink_otp WHERE challenge_id=%s',(second,))=='c'*64)
    deny('OTP_CONTACT_CANNOT_REBIND',bind,(actor,second,'d'*64),'CREDIT_OTP_CONTACT_IMMUTABLE')
    value('SELECT credit.fink_otp_delivery(%s,%s)',(second,'SENT'))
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
    # Receipt storage is a custody/fencing boundary, NOT a real credit Booking implementation.
    import secrets,hmac,hashlib
    receipt_key=secrets.token_bytes(48)
    with connect('fink_credit_migrator') as c:
        c.execute("INSERT INTO credit_funding_guard.bank_result_key VALUES('isolated-bank-result',%s)",(receipt_key,))
        receipt_intent=c.execute("INSERT INTO credit.fink_funding_intent(identity_id,contract_id,kind,request_key,amount,external_account_id) VALUES(%s,%s,'DRAW','receipt-fixture',100,7) RETURNING intent_id",(actor,cid)).fetchone()[0]
        c.execute("INSERT INTO credit.fink_funding_reservation(intent_id,contract_id,kind,amount) VALUES(%s,%s,'DRAW',100)",(receipt_intent,cid))
    deny('BANK_RECEIPT_KEY_APP_READ_DENIED','SELECT secret FROM credit_funding_guard.bank_result_key',(),'permission denied')
    receipt_token=uuid4();claim(receipt_token)
    value(record,(receipt_token,receipt_intent,'REMOTE_UNKNOWN',None,None,None))
    from datetime import datetime,timezone
    request_no=value('SELECT request_no FROM credit.fink_funding_intent WHERE intent_id=%s',(receipt_intent,))
    proof={'operationId':str(receipt_intent),'contractId':str(cid),'partyId':str(actor),'memberId':7001,'accountId':7,'requestNo':request_no,'kind':'DRAW','amount':100,'status':'SUCCEEDED','cashUsed':0,'borrowed':100,'paid':0,'balanceAfter':100,'approvalHash':'a'*64,'occurredAt':datetime.now(timezone.utc).isoformat(),'legs':[{'kind':'CREDIT','requestNo':'CI'+hashlib.sha256(str(receipt_intent).encode()).hexdigest()[:28],'txNo':'isolated-bank-leg','amount':100}]}
    body=json.dumps(proof);signature=hmac.digest(receipt_key,body.encode(),'sha256')
    accept='SELECT credit.accept_fink_bank_receipt(%s,%s,%s,%s,%s)'
    args=(receipt_token,receipt_intent,body,signature,'isolated-bank-result')
    deny('BANK_RECEIPT_FORGED_SIGNATURE',accept,(receipt_token,receipt_intent,body,b'0'*32,'isolated-bank-result'),'CREDIT_BANK_RECEIPT_UNTRUSTED')
    deny('BANK_RECEIPT_WRONG_WORKER',accept,(uuid4(),receipt_intent,body,signature,'isolated-bank-result'),'CREDIT_FUNDING_LEASE_LOST')
    altered=dict(proof,accountId=8);altered_body=json.dumps(altered)
    deny('BANK_RECEIPT_OWNER_BINDING',accept,(receipt_token,receipt_intent,altered_body,hmac.digest(receipt_key,altered_body.encode(),'sha256'),'isolated-bank-result'),'CREDIT_BANK_RECEIPT_MISMATCH')
    value(accept,args);value(accept,args);check('BANK_RECEIPT_IDEMPOTENT',value('SELECT count(*) FROM credit.fink_bank_receipt WHERE intent_id=%s',(receipt_intent,))==1)
    deny('BANK_RECEIPT_DIRECT_INSERT_DENIED','INSERT INTO credit.fink_bank_receipt(intent_id,payload,key_id,signature) VALUES(%s,%s,%s,%s)',(receipt_intent,body,'isolated-bank-result',signature),'permission denied')
    check('BANK_RECEIPT_NOT_FINANCIAL_BOOKING',value('SELECT used_principal FROM credit.loan_contract WHERE contract_id=%s',(cid,))==0 and value('SELECT status FROM credit.fink_funding_reservation WHERE intent_id=%s',(receipt_intent,))=='HELD')
    result['new_scope']='OTP_SQL_LIFECYCLE;FUNDING_METADATA_FENCING_ONLY;NO_SMS;NO_REAL_BANK;NO_ACTIVATION'

if __name__=='__main__':
    harness.RESULT=harness.LOCAL/'phase094cd-results.json'
    try:harness.main(max_version=23,extra=extra,include_http=False)
    except Exception as e:raise SystemExit('PHASE094CD_FAILED '+type(e).__name__+'; see ignored result') from None
