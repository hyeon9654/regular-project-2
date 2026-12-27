"""Phase 04: synthetic principals only; isolated rows rolled back unless race tests say otherwise."""
from uuid import uuid4
from concurrent.futures import ThreadPoolExecutor
import threading
from decimal import Decimal
import pytest
import psycopg
from psycopg.rows import dict_row
from pg_runtime import connection


def principal(c, role='CUSTOMER', approve=False):
    actor=uuid4()
    c.execute('INSERT INTO credit.test_member(member_id,display_name) VALUES(%s,%s)',(actor,'PHASE04_'+actor.hex))
    c.execute('INSERT INTO credit.demo_principal VALUES(%s,%s,%s)',(actor,role,approve))
    if role=='CUSTOMER':
        c.execute("INSERT INTO credit.drawdown_eligibility VALUES(%s,'CLEAR','CLEAR','CLEAR','CLEAR',true,clock_timestamp(),'TEST_FIXTURE')",(actor,))
    return actor


def submit(c, actor, amount=5000000, day=15):
    with c.cursor(row_factory=dict_row) as q:
        q.execute('SELECT * FROM credit.submit_application(%s,%s,%s,5000000,0.05)',(actor,amount,day))
        return q.fetchone()


@pytest.fixture
def workflow():
    c=connection('credit_owner'); actor=principal(c)
    c.execute('SET LOCAL ROLE fink_credit_app')
    try: yield c,actor
    finally: c.rollback(); c.close()


def test_application_recommendation_and_duplicate(workflow):
    c,actor=workflow; a=submit(c,actor,10000000)
    assert a['status']=='SUBMITTED' and a['recommended_limit']==5000000 and a['recommended_rate']==Decimal('.05')
    with pytest.raises(psycopg.Error,match='CREDIT_OPEN_APPLICATION_EXISTS'):
        with c.transaction(): submit(c,actor)


@pytest.mark.parametrize('amount,day',[(499999,15),(30100000,15),(550000,15),(500000,0),(500000,29)])
def test_application_invalid_limits_and_days(workflow,amount,day):
    c,actor=workflow
    with pytest.raises(psycopg.errors.CheckViolation):
        with c.transaction(): submit(c,actor,amount,day)


@pytest.mark.parametrize('change,code',[("fds='RESTRICTED'",'RESTRICTED'),("explanation='UNKNOWN'",'UNKNOWN'),
        ("confirmed=false",'UNKNOWN'),("observed_at=clock_timestamp()-interval '60 seconds'",'EXPIRED'),
        ("observed_at=clock_timestamp()+interval '1 minute'",'UNKNOWN')])
def test_application_fail_closed(workflow,change,code):
    c,actor=workflow; c.execute('RESET ROLE')
    c.execute('UPDATE credit.drawdown_eligibility SET '+change+' WHERE member_id=%s',(actor,))
    c.execute('SET LOCAL ROLE fink_credit_app')
    with pytest.raises(psycopg.Error,match='CREDIT_ELIGIBILITY_'+code):
        with c.transaction(): submit(c,actor)


def test_application_app_has_no_direct_write(workflow):
    c,actor=workflow
    with pytest.raises(psycopg.errors.InsufficientPrivilege):
        with c.transaction(): c.execute("DELETE FROM credit.loan_application WHERE member_id=%s",(actor,))


def review(c,staff,aid,approve=True,limit=5000000,rate='.05',reason='Educational review'):
    with c.cursor(row_factory=dict_row) as q:
        q.execute('SELECT * FROM credit.review_application(%s,%s,%s,%s,%s,%s)',(staff,aid,approve,limit,rate,reason))
        return q.fetchone()


def test_staff_approval_is_not_activation_and_cannot_repeat(workflow):
    c,actor=workflow; a=submit(c,actor); c.execute('RESET ROLE'); staff=principal(c,'STAFF',True); c.execute('SET LOCAL ROLE fink_credit_app')
    approved=review(c,staff,a['application_id'])
    assert approved['status']=='APPROVED' and approved['contract_id'] is None
    assert c.execute('SELECT count(*) FROM credit.application_review WHERE application_id=%s',(a['application_id'],)).fetchone()==(1,)
    with pytest.raises(psycopg.Error,match='CREDIT_APPLICATION_STATE_CONFLICT'):
        with c.transaction(): review(c,staff,a['application_id'])


@pytest.mark.parametrize('role,can_approve',[('CUSTOMER',False),('STAFF',False)])
def test_review_role_is_database_verified(workflow,role,can_approve):
    c,actor=workflow; a=submit(c,actor); c.execute('RESET ROLE'); staff=principal(c,role,can_approve); c.execute('SET LOCAL ROLE fink_credit_app')
    with pytest.raises(psycopg.Error,match='CREDIT_FORBIDDEN'):
        with c.transaction(): review(c,staff,a['application_id'])


@pytest.mark.parametrize('limit,rate,reason',[(510000,'.05','ok'),(5100000,'.05','ok'),(5000000,'.13','ok'),(5000000,'.05',' ')])
def test_review_invalid_conditions_rollback(workflow,limit,rate,reason):
    c,actor=workflow; a=submit(c,actor); c.execute('RESET ROLE'); staff=principal(c,'STAFF',True); c.execute('SET LOCAL ROLE fink_credit_app')
    with pytest.raises(psycopg.Error,match='CREDIT_INVALID_INPUT'):
        with c.transaction(): review(c,staff,a['application_id'],limit=limit,rate=rate,reason=reason)
    assert c.execute('SELECT status FROM credit.loan_application WHERE application_id=%s',(a['application_id'],)).fetchone()==('SUBMITTED',)


def test_rejection_history_is_immutable(workflow):
    c,actor=workflow; a=submit(c,actor); c.execute('RESET ROLE'); staff=principal(c,'STAFF',True); c.execute('SET LOCAL ROLE fink_credit_app')
    assert review(c,staff,a['application_id'],False)['status']=='REJECTED'
    c.execute('RESET ROLE')
    with pytest.raises(psycopg.Error,match='CREDIT_WORKFLOW_HISTORY_IMMUTABLE'):
        with c.transaction(): c.execute('DELETE FROM credit.application_review WHERE application_id=%s',(a['application_id'],))


def agreed(c,actor):
    a=submit(c,actor); c.execute('RESET ROLE'); staff=principal(c,'STAFF',True); c.execute('SET LOCAL ROLE fink_credit_app')
    a=review(c,staff,a['application_id'])
    c.execute("SELECT * FROM credit.accept_terms(%s,%s,%s,'EDU-2026-01')",(actor,a['application_id'],a['conditions_version']))
    return a


def issue(c,actor,a):
    cid=uuid4(); c.execute('SELECT * FROM credit.issue_agreement_otp(%s,%s,%s,%s)',(actor,a['application_id'],cid,'a'*64)); return cid


def activate(c,actor,a,cid):
    with c.cursor(row_factory=dict_row) as q:
        q.execute('SELECT * FROM credit.activate_application(%s,%s,%s,%s)',(actor,a['application_id'],cid,a['conditions_version']))
        return q.fetchone()


def test_terms_tamper_and_other_customer(workflow):
    c,actor=workflow; a=agreed(c,actor)
    for who,version,code in [(actor,uuid4(),'CREDIT_TERMS_CHANGED'),(uuid4(),a['conditions_version'],'CREDIT_FORBIDDEN')]:
        with pytest.raises(psycopg.Error,match=code):
            with c.transaction(): c.execute("SELECT * FROM credit.accept_terms(%s,%s,%s,'EDU-2026-01')",(who,a['application_id'],version))


def test_otp_resend_failure_lockout_and_secret_column_permission(workflow):
    c,actor=workflow; a=agreed(c,actor); cid=issue(c,actor,a)
    with pytest.raises(psycopg.Error,match='CREDIT_OTP_RESEND_LIMIT'):
        with c.transaction(): issue(c,actor,a)
    for i in range(5):
        assert c.execute('SELECT credit.verify_agreement_otp(%s,%s,%s,%s)',(actor,a['application_id'],cid,'b'*64)).fetchone()==('OTP_INVALID',)
    assert c.execute('SELECT credit.verify_agreement_otp(%s,%s,%s,%s)',(actor,a['application_id'],cid,'a'*64)).fetchone()==('OTP_LOCKED',)
    assert c.execute('SELECT failures FROM credit.agreement_otp WHERE challenge_id=%s',(cid,)).fetchone()==(5,)
    with pytest.raises(psycopg.errors.InsufficientPrivilege):
        with c.transaction(): c.execute('SELECT verifier FROM credit.agreement_otp')


def test_otp_activation_atomic_recheck_replay_and_no_implicit_clearance(workflow):
    c,actor=workflow; a=agreed(c,actor); cid=issue(c,actor,a)
    with pytest.raises(psycopg.Error,match='CREDIT_OTP_REQUIRED'):
        with c.transaction(): activate(c,actor,a,cid)
    assert c.execute('SELECT credit.verify_agreement_otp(%s,%s,%s,%s)',(actor,a['application_id'],cid,'a'*64)).fetchone()==('VERIFIED',)
    c.execute('RESET ROLE'); c.execute("UPDATE credit.drawdown_eligibility SET frozen='RESTRICTED' WHERE member_id=%s",(actor,)); c.execute('SET LOCAL ROLE fink_credit_app')
    with pytest.raises(psycopg.Error,match='CREDIT_ELIGIBILITY_RESTRICTED'):
        with c.transaction(): activate(c,actor,a,cid)
    assert c.execute('SELECT consumed_at FROM credit.agreement_otp WHERE challenge_id=%s',(cid,)).fetchone()==(None,)
    c.execute('RESET ROLE'); c.execute("UPDATE credit.drawdown_eligibility SET frozen='CLEAR',observed_at=clock_timestamp() WHERE member_id=%s",(actor,)); c.execute('SET LOCAL ROLE fink_credit_app')
    activated=activate(c,actor,a,cid); assert activated['status']=='ACTIVATED'
    assert activate(c,actor,a,cid)['contract_id']==activated['contract_id']
    assert c.execute('SELECT count(*) FROM credit.loan_contract WHERE member_id=%s',(actor,)).fetchone()==(1,)
    assert c.execute('SELECT count(*) FROM credit.repayment_clearance WHERE contract_id=%s',(activated['contract_id'],)).fetchone()==(0,)
    with pytest.raises(psycopg.Error,match='CREDIT_ACTIVE_CONTRACT_EXISTS'):
        with c.transaction(): submit(c,actor)
    c.execute('SET CONSTRAINTS ALL IMMEDIATE')


def test_expired_and_superseded_otp(workflow):
    c,actor=workflow; a=agreed(c,actor); old=issue(c,actor,a)
    c.execute('RESET ROLE'); c.execute("UPDATE credit.agreement_otp SET issued_at=clock_timestamp()-interval '6 minutes',expires_at=clock_timestamp()-interval '1 minute' WHERE challenge_id=%s",(old,)); c.execute('SET LOCAL ROLE fink_credit_app')
    assert c.execute('SELECT credit.verify_agreement_otp(%s,%s,%s,%s)',(actor,a['application_id'],old,'a'*64)).fetchone()==('OTP_EXPIRED',)
    new=issue(c,actor,a)
    assert c.execute('SELECT credit.verify_agreement_otp(%s,%s,%s,%s)',(actor,a['application_id'],old,'a'*64)).fetchone()==('OTP_REQUIRED',)
    assert new!=old


def test_activation_failure_after_contract_insert_rolls_back_all_new_objects(workflow):
    c,actor=workflow; a=agreed(c,actor); cid=issue(c,actor,a)
    c.execute('SELECT credit.verify_agreement_otp(%s,%s,%s,%s)',(actor,a['application_id'],cid,'a'*64))
    c.execute('RESET ROLE'); c.execute('SET CONSTRAINTS ALL IMMEDIATE')
    c.execute("CREATE FUNCTION pg_temp.fail_activation() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN IF NEW.status='ACTIVATED' THEN RAISE EXCEPTION 'TEST_ONLY_ACTIVATION_FAILURE'; END IF; RETURN NEW; END $$")
    c.execute('CREATE TRIGGER test_only_fail_activation BEFORE UPDATE ON credit.loan_application FOR EACH ROW EXECUTE FUNCTION pg_temp.fail_activation()')
    c.execute('SET CONSTRAINTS ALL DEFERRED'); c.execute('SET LOCAL ROLE fink_credit_app')
    with pytest.raises(psycopg.Error,match='TEST_ONLY_ACTIVATION_FAILURE'):
        with c.transaction(): activate(c,actor,a,cid)
    assert c.execute('SELECT count(*) FROM credit.loan_contract WHERE member_id=%s',(actor,)).fetchone()==(0,)
    assert c.execute('SELECT count(*) FROM credit.customer_account WHERE member_id=%s',(actor,)).fetchone()==(0,)
    assert c.execute('SELECT consumed_at FROM credit.agreement_otp WHERE challenge_id=%s',(cid,)).fetchone()==(None,)
    assert c.execute('SELECT status FROM credit.loan_application WHERE application_id=%s',(a['application_id'],)).fetchone()==('AGREED',)


def test_concurrent_applications_use_separate_connections_and_one_open_slot():
    with connection('credit_owner') as c: actor=principal(c)
    gate=threading.Barrier(2)
    def worker():
        with connection() as c:
            gate.wait(timeout=10)
            try: submit(c,actor); c.commit(); return 'OK'
            except psycopg.Error as e:
                c.rollback(); return 'DUPLICATE' if 'CREDIT_OPEN_APPLICATION_EXISTS' in str(e) else 'UNEXPECTED'
    with ThreadPoolExecutor(max_workers=2) as pool: results=list(pool.map(lambda _:worker(),range(2)))
    assert sorted(results)==['DUPLICATE','OK']
    with connection() as c: assert c.execute('SELECT count(*) FROM credit.loan_application WHERE member_id=%s',(actor,)).fetchone()==(1,)


def test_concurrent_activation_returns_one_contract_and_consumes_once():
    with connection('credit_owner') as c:
        actor=principal(c); a=agreed(c,actor); cid=issue(c,actor,a)
        c.execute('SELECT credit.verify_agreement_otp(%s,%s,%s,%s)',(actor,a['application_id'],cid,'a'*64))
    gate=threading.Barrier(2)
    def worker():
        with connection() as c:
            gate.wait(timeout=10); result=activate(c,actor,a,cid); c.commit(); return result['contract_id']
    with ThreadPoolExecutor(max_workers=2) as pool: results=list(pool.map(lambda _:worker(),range(2)))
    assert results[0]==results[1]
    with connection() as c:
        assert c.execute('SELECT count(*) FROM credit.loan_contract WHERE member_id=%s',(actor,)).fetchone()==(1,)
        assert c.execute('SELECT count(*) FROM credit.agreement_otp WHERE application_id=%s AND consumed_at IS NOT NULL',(a['application_id'],)).fetchone()==(1,)
