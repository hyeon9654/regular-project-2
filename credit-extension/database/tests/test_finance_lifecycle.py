"""Lifecycle proofs, combined rounding and database-backed job claims."""
from datetime import timedelta
from decimal import Decimal
from uuid import uuid4
import pytest
import psycopg
from pg_runtime import connection
from test_drawdown import seed,call
from test_workflow import principal

@pytest.fixture
def case():
    c=connection('credit_owner');d=seed(c);staff=principal(c,'STAFF',True)
    c.execute('SELECT credit.enable_finance(%s,%s)',(d['member'],d['contract']));c.execute('SET LOCAL ROLE fink_credit_app')
    try:yield c,d,staff
    finally:c.rollback();c.close()

def test_extension_approval_consent_otp_atomic_application(case):
    c,d,staff=case
    eid,cv,old,new=c.execute('SELECT extension_id,conditions_version,old_maturity,new_maturity FROM credit.request_extension(%s,%s)',(d['member'],d['contract'])).fetchone()
    previous=cv
    cv=c.execute('SELECT conditions_version FROM credit.decide_extension(%s,%s,true,.06,\'educational\')',(staff,eid)).fetchone()[0]
    with pytest.raises(psycopg.Error,match='CREDIT_TERMS_CHANGED'):
        with c.transaction():c.execute('SELECT credit.consent_extension(%s,%s,%s)',(d['member'],eid,previous))
    assert c.execute('SELECT credit.effective_maturity(%s)',(d['contract'],)).fetchone()==(old,)
    c.execute('SELECT credit.consent_extension(%s,%s,%s)',(d['member'],eid,cv))
    challenge=uuid4();c.execute('SELECT credit.issue_extension_otp(%s,%s,%s,%s)',(d['member'],eid,challenge,'a'*64))
    with pytest.raises(psycopg.Error,match='CREDIT_OTP_REQUIRED'):
        with c.transaction():c.execute('SELECT * FROM credit.apply_extension(%s,%s,%s,%s)',(d['member'],eid,cv,challenge))
    assert c.execute('SELECT credit.verify_extension_otp(%s,%s,%s,%s)',(d['member'],eid,challenge,'b'*64)).fetchone()==('OTP_INVALID',)
    assert c.execute('SELECT credit.verify_extension_otp(%s,%s,%s,%s)',(d['member'],eid,challenge,'a'*64)).fetchone()==('VERIFIED',)
    c.execute('SELECT * FROM credit.apply_extension(%s,%s,%s,%s)',(d['member'],eid,cv,challenge))
    c.execute('SELECT * FROM credit.apply_extension(%s,%s,%s,%s)',(d['member'],eid,cv,challenge))
    assert c.execute('SELECT credit.effective_maturity(%s)',(d['contract'],)).fetchone()==(new,)
    assert c.execute('SELECT maturity_date FROM credit.loan_contract WHERE contract_id=%s',(d['contract'],)).fetchone()==(old,)

def test_closure_blocks_draw_and_requires_final_close_day_bill(case):
    c,d,staff=case;c.execute('SELECT credit.request_closure(%s,%s)',(d['member'],d['contract']))
    with pytest.raises(psycopg.Error,match='CREDIT_CLOSING'):
        with c.transaction():call(c,d,1,'closed')
    with pytest.raises(psycopg.Error,match='CREDIT_CLOSURE_OBLIGATIONS'):
        with c.transaction():c.execute('SELECT credit.complete_closure(%s)',(d['contract'],))
    with pytest.raises(psycopg.Error,match='CREDIT_CLOSURE_OBLIGATIONS'):
        with c.transaction():c.execute("UPDATE credit.loan_contract SET status='CLOSED',version=version+1,updated_at=clock_timestamp() WHERE contract_id=%s",(d['contract'],))

def test_job_token_single_claim_and_terminal_no_reexecution(case):
    c,d,staff=case;day=c.execute('SELECT current_date').fetchone()[0];token=uuid4()
    assert c.execute("SELECT credit.claim_finance_job(%s,%s,'AUTO',%s)",(d['contract'],day,token)).fetchone()==(True,)
    assert c.execute("SELECT credit.claim_finance_job(%s,%s,'AUTO',%s)",(d['contract'],day,uuid4())).fetchone()==(False,)
    c.execute("SELECT credit.finish_finance_job(%s,%s,'AUTO',%s,'SUCCEEDED',NULL)",(d['contract'],day,token))
    assert c.execute("SELECT credit.claim_finance_job(%s,%s,'AUTO',%s)",(d['contract'],day,uuid4())).fetchone()==(False,)

def test_abandoned_job_lease_recovers_with_bounded_attempts(case):
    c,d,staff=case;day=c.execute('SELECT current_date').fetchone()[0]
    for attempt in range(1,4):
        token=uuid4()
        assert c.execute("SELECT credit.claim_finance_job(%s,%s,'RECOVER',%s)",(d['contract'],day,token)).fetchone()==(True,)
        assert c.execute("SELECT attempts FROM credit.finance_job WHERE contract_id=%s AND business_date=%s AND job_type='RECOVER'",(d['contract'],day)).fetchone()==(attempt,)
        # Simulates process termination: committed RUNNING row with an expired lease.
        c.execute('RESET ROLE');c.execute("UPDATE credit.finance_job SET lease_until=clock_timestamp()-interval '1 second' WHERE contract_id=%s",(d['contract'],));c.execute('SET LOCAL ROLE fink_credit_app')
    assert c.execute("SELECT credit.claim_finance_job(%s,%s,'RECOVER',%s)",(d['contract'],day,uuid4())).fetchone()==(False,)

def test_final_close_day_invoice_then_fraction_discard_and_closed_contract():
    c=connection('credit_owner')
    try:
        today=c.execute("SELECT (clock_timestamp() AT TIME ZONE 'Asia/Seoul')::date").fetchone()[0]
        d=seed(c,start=today-timedelta(days=2));c.execute('SELECT credit.enable_finance(%s,%s)',(d['member'],d['contract']))
        c.execute("INSERT INTO credit.daily_interest SELECT %s,g::date,0,.05,'NORMAL',365,0,clock_timestamp() FROM generate_series(%s::timestamp,%s::timestamp,interval '1 day') g",(d['contract'],today-timedelta(days=2),today-timedelta(days=1)))
        c.execute('SELECT credit.request_closure(%s,%s)',(d['member'],d['contract']))
        # Explicit past closing-request fixture, not a runtime backdating capability.
        c.execute('UPDATE credit.contract_closure SET requested_date=%s WHERE contract_id=%s',(today-timedelta(days=1),d['contract']))
        c.execute("INSERT INTO credit.interest_invoice(contract_id,due_date,period_start,period_end,normal_accrued,overdue_accrued,normal_carry_in,overdue_carry_in,normal_due,overdue_due,normal_carry_out,overdue_carry_out,collection_state) VALUES(%s,%s,%s,%s,.5,0,0,0,0,0,.5,0,'READY')",(d['contract'],today-timedelta(days=1),today-timedelta(days=2),today-timedelta(days=1)))
        c.execute('SET LOCAL ROLE fink_credit_app');c.execute('SELECT * FROM credit.finalize_interest_invoice(%s,%s)',(d['contract'],today))
        c.execute('SELECT credit.complete_closure(%s)',(d['contract'],))
        assert c.execute('SELECT status,discarded_fraction FROM credit.contract_closure WHERE contract_id=%s',(d['contract'],)).fetchone()==('CLOSED',Decimal('.5'))
        assert c.execute('SELECT status FROM credit.loan_contract WHERE contract_id=%s',(d['contract'],)).fetchone()==('CLOSED',)
        c.execute('SET CONSTRAINTS ALL IMMEDIATE')
    finally:c.rollback();c.close()
def test_combined_fraction_is_charged_once_with_single_remainder():
    c=connection('credit_owner')
    try:
        today=c.execute("SELECT (clock_timestamp() AT TIME ZONE 'Asia/Seoul')::date").fetchone()[0]
        start=(today-timedelta(days=70)).replace(day=13);d=seed(c,start=start)
        c.execute("INSERT INTO credit.daily_interest VALUES(%s,%s,3650,.06,'NORMAL',365,.6,clock_timestamp()),(%s,%s,3650,.06,'OVERDUE_PRINCIPAL',365,.6,clock_timestamp())",(d['contract'],start,d['contract'],start+timedelta(days=1)))
        due=start.replace(day=15);c.execute('SET LOCAL ROLE fink_credit_app')
        r=c.execute('SELECT normal_due,overdue_due,normal_carry_out+overdue_carry_out,rounding_policy FROM credit.finalize_interest_invoice(%s,%s)',(d['contract'],due)).fetchone()
        assert r==(0,1,Decimal('.2'),'TOTAL_ONCE')
    finally:c.rollback();c.close()
