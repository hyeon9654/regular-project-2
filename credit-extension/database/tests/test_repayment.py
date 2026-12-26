"""Principal-only test ledger: explicit interest/funding clearance, never inferred from absent interest tables."""
from concurrent.futures import ThreadPoolExecutor
from decimal import Decimal
import threading
import pytest
import psycopg
from psycopg.rows import dict_row
from pg_runtime import connection
from test_drawdown import seed,call,totals
from test_postgres import wait_for_lock

def approve(c,d):
    c.execute("INSERT INTO credit.repayment_clearance VALUES(%s,'NONE','CLEAR','TEST_FIXTURE')",(d['contract'],))

def repay(c,d,amount,key='repay'):
    with c.cursor(row_factory=dict_row) as cursor:
        cursor.execute('SELECT * FROM credit.reserve_repayment(%s,%s,%s,%s)',(d['member'],d['contract'],amount,key));r=cursor.fetchone()
        if r['status']=='SUCCEEDED':return r
        cursor.execute('SELECT * FROM credit.execute_repayment(%s)',(r['operation_id'],));return cursor.fetchone()

@pytest.fixture
def case():
    c=connection('credit_owner');d=seed(c,limit=5000000);approve(c,d);c.execute('SET LOCAL ROLE fink_credit_app');call(c,d,3000000,'initial')
    try:yield c,d
    finally:c.rollback();c.close()

def reject(c,d,amount,code,key='rejected'):
    before=totals(c,d)
    with pytest.raises(psycopg.Error) as e:
        with c.transaction():repay(c,d,amount,key)
    assert code in str(e.value);assert totals(c,d)==before

def test_integrated_five_million_contract(case):
    c,d=case
    repay(c,d,1000000,'partial');call(c,d,2000000,'additional');r=repay(c,d,4000000,'full')
    assert totals(c,d)==(0,0,4);assert r['available_after']==5000000
    assert c.execute('SELECT status FROM credit.loan_contract WHERE contract_id=%s',(d['contract'],)).fetchone()==('ACTIVE',)
    c.execute('SET CONSTRAINTS ALL IMMEDIATE');c.execute('SET CONSTRAINTS ALL DEFERRED')
    assert call(c,d,1,'redraw')['principal_after']==1

@pytest.mark.parametrize('amount,code',[(0,'INVALID_REPAYMENT_AMOUNT'),(-1,'INVALID_REPAYMENT_AMOUNT'),(Decimal('0.1'),'INVALID_REPAYMENT_AMOUNT'),(3000001,'EXCEEDS_PRINCIPAL')])
def test_rejected_amounts(case,amount,code):reject(*case,amount,'CREDIT_'+code)

def test_one_won_replay_cross_kind_key_and_conflict(case):
    c,d=case;r=repay(c,d,1,'initial') # same key as drawdown is a different operation scope
    assert repay(c,d,Decimal('1.000'),'initial')==r
    reject(c,d,2,'CREDIT_IDEMPOTENCY_CONFLICT','initial')
    assert totals(c,d)==(2999999,2999999,2)

@pytest.mark.parametrize('field,value,code',[('funding_state','UNKNOWN','REPAYMENT_CLEARANCE_REQUIRED'),('funding_state','RESTRICTED','ELIGIBILITY_RESTRICTED'),('priority_debt_state','UNKNOWN','REPAYMENT_CLEARANCE_REQUIRED'),('priority_debt_state','DUE','PRIORITY_DEBT_PRESENT')])
def test_clearance_boundary(case,field,value,code):
    c,d=case;c.execute('RESET ROLE');c.execute('UPDATE credit.repayment_clearance SET '+field+'=%s WHERE contract_id=%s',(value,d['contract']));c.execute('SET LOCAL ROLE fink_credit_app')
    reject(c,d,1,'CREDIT_'+code)

def test_fds_delinquency_do_not_block_clear_funds_but_frozen_cash_does(case):
    c,d=case;c.execute('RESET ROLE');c.execute("UPDATE credit.drawdown_eligibility SET fds='RESTRICTED',delinquency='RESTRICTED' WHERE member_id=%s",(d['member'],));c.execute('SET LOCAL ROLE fink_credit_app')
    repay(c,d,1,'restricted-customer')
    c.execute('RESET ROLE');c.execute("UPDATE credit.customer_account SET status='FROZEN' WHERE account_id=%s",(d['account'],));c.execute('SET LOCAL ROLE fink_credit_app');reject(c,d,1,'CREDIT_INVALID_PAYOUT_ACCOUNT')

def test_expired_contract_can_repay():
    with connection('credit_owner') as c:
        start=c.execute("SELECT (CURRENT_DATE-interval '2 years')::date").fetchone()[0]
        d=seed(c,start=start);approve(c,d)
        # Explicit synthetic preexisting principal, not an expiry bypass in drawdown.
        from test_postgres import journal
        # Bindings prohibit raw posting, so create a current fixture, fund it, then test time via
        # a separately preposted account attached to an expired contract in this rollback-only fixture.
        d2=seed(c);approve(c,d2);c.execute('SET LOCAL ROLE fink_credit_app');call(c,d2,100,'fund')
        c.execute('RESET ROLE');c.execute('SET CONSTRAINTS ALL IMMEDIATE');c.execute('SET CONSTRAINTS ALL DEFERRED')
        c.execute('ALTER TABLE credit.loan_contract DISABLE TRIGGER USER')
        c.execute("UPDATE credit.loan_contract SET start_date=(CURRENT_DATE-interval '2 years')::date,maturity_date=(CURRENT_DATE-interval '1 year')::date WHERE contract_id=%s",(d2['contract'],))
        c.execute('ALTER TABLE credit.loan_contract ENABLE TRIGGER USER');c.execute('SET LOCAL ROLE fink_credit_app')
        assert repay(c,d2,100)['principal_after']==0;c.rollback()

def test_cash_shortage_and_foreign_owner(case):
    c,d=case;c.execute('RESET ROLE')
    # Ordinary synthetic transfer of cash to an unrelated liability, preserving principal.
    from test_postgres import journal
    j,_,_=journal(c)
    c.execute('INSERT INTO credit.journal_line VALUES(%s,3,%s,3000000,0)',(j,d['deposit']))
    other=seed(c);c.execute('INSERT INTO credit.journal_line VALUES(%s,4,%s,0,3000000)',(j,other['deposit']))
    c.execute("UPDATE credit.journal SET status='POSTED',posted_at=clock_timestamp() WHERE journal_id=%s",(j,))
    c.execute('SET LOCAL ROLE fink_credit_app');reject(c,d,1,'CREDIT_INSUFFICIENT_CASH')
    reject(c,dict(d,member=other['member']),1,'CREDIT_CONTRACT_OWNER_MISMATCH')

@pytest.mark.parametrize('table,event,condition',[('journal','AFTER INSERT',"NEW.event_type='CREDIT_REPAYMENT'"),('journal_line','AFTER INSERT','NEW.line_no=2'),('journal','AFTER UPDATE OF status',"NEW.status='POSTED'"),('loan_contract','AFTER UPDATE OF used_principal','NEW.used_principal<OLD.used_principal'),('drawdown_operation','BEFORE UPDATE OF status',"NEW.status='SUCCEEDED'"),('drawdown_operation','AFTER UPDATE OF status',"NEW.status='SUCCEEDED'")])
def test_each_failure_rolls_back_and_retries(case,table,event,condition):
    c,d=case;c.execute('RESET ROLE')
    c.execute("CREATE FUNCTION pg_temp.repay_failure() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN RAISE EXCEPTION 'TEST_REPAY_FAILURE'; END $$")
    c.execute('CREATE TRIGGER test_repay_failure '+event+' ON credit.'+table+' FOR EACH ROW WHEN ('+condition+') EXECUTE FUNCTION pg_temp.repay_failure()')
    c.execute('SET LOCAL ROLE fink_credit_app');reject(c,d,100,'TEST_REPAY_FAILURE','retry')
    c.execute('RESET ROLE');c.execute('DROP TRIGGER test_repay_failure ON credit.'+table);c.execute('SET LOCAL ROLE fink_credit_app');assert repay(c,d,100,'retry')['principal_after']==2999900

@pytest.mark.parametrize('same,amounts,expected',[(True,(600,600),400),(False,(600,600),400),(False,(200,300),500)])
def test_repayment_races(same,amounts,expected):
    with connection('credit_owner') as owner:d=seed(owner);approve(owner,d)
    with connection() as c:call(c,d,1000,'fund')
    state={};started=threading.Event()
    def worker():
        with connection() as c:
            state['pid']=c.execute('SELECT pg_backend_pid()').fetchone()[0];started.set()
            try:r=repay(c,d,amounts[1],'first' if same else 'second');c.commit();return r
            except psycopg.Error as e:c.rollback();return str(e)
    with connection() as first,ThreadPoolExecutor(max_workers=1) as pool:
        initial=repay(first,d,amounts[0],'first');future=pool.submit(worker);assert started.wait(3);wait_for_lock(state['pid']);first.commit();r=future.result(7)
        if same:assert r['operation_id']==initial['operation_id']
        elif expected==400:assert 'CREDIT_EXCEEDS_PRINCIPAL' in r
        else:assert r['principal_after']==expected
    with connection() as c:assert totals(c,d)[:2]==(expected,expected)

def test_draw_and_repay_race():
    with connection('credit_owner') as owner:d=seed(owner);approve(owner,d)
    with connection() as c:call(c,d,1000,'fund')
    def work(kind):
        with connection() as c:return (call(c,d,300,'mixed') if kind=='D' else repay(c,d,200,'mixed'))['status']
    with ThreadPoolExecutor(max_workers=2) as pool:assert list(pool.map(work,['D','R']))==['SUCCEEDED','SUCCEEDED']
    with connection() as c:assert totals(c,d)==(1100,1100,3)

def test_simultaneous_repayments_cannot_overdraw_cash():
    with connection('credit_owner') as owner:d=seed(owner);approve(owner,d)
    with connection() as c:call(c,d,1000,'fund')
    with connection('credit_owner') as owner:
        other=seed(owner)
        from test_postgres import journal
        j,_,_=journal(owner)
        owner.execute('INSERT INTO credit.journal_line VALUES(%s,3,%s,600,0)',(j,d['deposit']))
        owner.execute('INSERT INTO credit.journal_line VALUES(%s,4,%s,0,600)',(j,other['deposit']))
        owner.execute("UPDATE credit.journal SET status='POSTED',posted_at=clock_timestamp() WHERE journal_id=%s",(j,))
    def work(key):
        with connection() as c:
            try:repay(c,d,300,key);c.commit();return 'SUCCESS'
            except psycopg.Error as e:c.rollback();return str(e)
    with ThreadPoolExecutor(max_workers=2) as pool:results=list(pool.map(work,['cash-a','cash-b']))
    assert results.count('SUCCESS')==1
    assert any('CREDIT_INSUFFICIENT_CASH' in r for r in results)
    with connection() as c:assert totals(c,d)==(700,100,2)
