"""Real PostgreSQL payment atomicity, priority and idempotency. Synthetic invoices only."""
from datetime import timedelta
from uuid import uuid4
from concurrent.futures import ThreadPoolExecutor
import threading
import pytest
import psycopg
from psycopg.rows import dict_row
from pg_runtime import connection
from test_drawdown import seed,call,totals

def invoice(c,d,normal=150,overdue=50,past=False):
    today=c.execute("SELECT (clock_timestamp() AT TIME ZONE 'Asia/Seoul')::date").fetchone()[0]
    due=today-timedelta(days=1) if past else today
    return c.execute("INSERT INTO credit.interest_invoice(contract_id,due_date,period_start,period_end,normal_accrued,overdue_accrued,normal_carry_in,overdue_carry_in,normal_due,overdue_due,normal_carry_out,overdue_carry_out,collection_state) "
     "VALUES(%s,%s,%s,%s,%s,%s,0,0,%s,%s,0,0,'READY') RETURNING invoice_id",(d['contract'],due,due-timedelta(days=1),due,normal,overdue,normal,overdue)).fetchone()[0]

def setup(c,amount=1000,normal=150,overdue=50,past=False):
    today=c.execute("SELECT (clock_timestamp() AT TIME ZONE 'Asia/Seoul')::date").fetchone()[0]
    d=seed(c,start=today-timedelta(days=2));call(c,d,amount,'fund')
    c.execute("INSERT INTO credit.daily_interest SELECT %s,g::date,0,.05,'NORMAL',365,0,clock_timestamp() FROM generate_series(%s::timestamp,%s::timestamp,interval '1 day') g",(d['contract'],today-timedelta(days=2),today-timedelta(days=1)))
    iid=invoice(c,d,normal,overdue,past)
    c.execute('SELECT credit.enable_finance(%s,%s)',(d['member'],d['contract']));return d,iid

def pay(c,d,mode='AUTO',amount=0,key='pay'):
    with c.cursor(row_factory=dict_row) as q:
        q.execute('SELECT * FROM credit.pay_finance(%s,%s,%s,%s,%s)',(d['member'],d['contract'],mode,amount,key));return q.fetchone()

@pytest.fixture
def case():
    c=connection('credit_owner');d,iid=setup(c);c.execute('SET LOCAL ROLE fink_credit_app')
    try:yield c,d,iid
    finally:c.rollback();c.close()

def test_cash_auto_and_replay_and_unpaid_balance(case):
    c,d,iid=case;r=pay(c,d)
    assert (r['normal_paid'],r['overdue_paid'],r['cash_after'],r['principal_after'])==(150,50,800,1000)
    assert pay(c,d)==r
    assert c.execute('SELECT normal_unpaid,overdue_unpaid FROM credit.invoice_balance WHERE invoice_id=%s',(iid,)).fetchone()==(0,0)
    c.execute('SET CONSTRAINTS ALL IMMEDIATE')

def test_general_priority_and_principal_only_rejection(case):
    c,d,iid=case
    with pytest.raises(psycopg.Error,match='CREDIT_PRIORITY_DEBT_PRESENT'):
        with c.transaction():pay(c,d,'PRINCIPAL',1)
    r=pay(c,d,'GENERAL',100)
    assert (r['overdue_paid'],r['normal_paid'],r['principal_paid'])==(50,50,0)
    r=pay(c,d,'GENERAL',200,'next')
    assert (r['normal_paid'],r['principal_paid'],r['principal_after'])==(100,100,900)
    c.execute('SET CONSTRAINTS ALL IMMEDIATE')

def test_borrow_and_payment_are_separate_journals_one_transaction():
    c=connection('credit_owner')
    try:
        d,iid=setup(c,amount=100);c.execute('SELECT credit.finance_consent(%s,%s,true,\'INTEREST_CREDIT_V1\')',(d['member'],d['contract']));c.execute('SET LOCAL ROLE fink_credit_app')
        r=pay(c,d);assert (r['borrowed'],r['principal_after'],r['cash_after'])==(100,200,0)
        assert r['borrow_operation'] is not None and r['journal_id'] is not None
        c.execute('SET CONSTRAINTS ALL IMMEDIATE')
    finally:c.rollback();c.close()

def test_restricted_borrow_still_uses_allowed_cash_and_blocks_new_draw():
    c=connection('credit_owner')
    try:
        d,iid=setup(c,amount=100,past=True);c.execute('SELECT credit.finance_consent(%s,%s,true,\'INTEREST_CREDIT_V1\')',(d['member'],d['contract']));c.execute('SET LOCAL ROLE fink_credit_app')
        r=pay(c,d);assert (r['borrowed'],r['overdue_paid'],r['normal_paid'],r['principal_after'])==(0,50,50,100)
        with pytest.raises(psycopg.Error,match='CREDIT_DELINQUENT'):
            with c.transaction():call(c,d,1,'restricted')
        c.execute('SET CONSTRAINTS ALL IMMEDIATE')
    finally:c.rollback();c.close()

def test_interest_journal_failure_rolls_back_borrow_and_allocations():
    c=connection('credit_owner')
    try:
        d,iid=setup(c,amount=100);c.execute('SELECT credit.finance_consent(%s,%s,true,\'INTEREST_CREDIT_V1\')',(d['member'],d['contract']))
        c.execute('SET CONSTRAINTS ALL IMMEDIATE');c.execute("CREATE FUNCTION pg_temp.fail_interest() RETURNS trigger LANGUAGE plpgsql AS $$BEGIN IF NEW.event_type='CREDIT_INTEREST_PAYMENT' THEN RAISE EXCEPTION 'TEST_PAYMENT_FAILURE'; END IF;RETURN NEW;END$$")
        c.execute('CREATE TRIGGER test_interest_failure BEFORE INSERT ON credit.journal FOR EACH ROW EXECUTE FUNCTION pg_temp.fail_interest()');c.execute('SET CONSTRAINTS ALL DEFERRED');c.execute('SET LOCAL ROLE fink_credit_app')
        before=totals(c,d)
        with pytest.raises(psycopg.Error,match='TEST_PAYMENT_FAILURE'):
            with c.transaction():pay(c,d)
        assert totals(c,d)==before
        assert c.execute('SELECT count(*) FROM credit.finance_payment WHERE contract_id=%s',(d['contract'],)).fetchone()==(0,)
        assert c.execute('SELECT normal_unpaid,overdue_unpaid FROM credit.invoice_balance WHERE invoice_id=%s',(iid,)).fetchone()==(150,50)
    finally:c.rollback();c.close()

@pytest.mark.parametrize('same_key',[True,False])
def test_payment_race_on_separate_connections_preserves_single_cash_source(same_key):
    with connection('credit_owner') as c:d,iid=setup(c,amount=100)
    gate=threading.Barrier(2)
    def worker(i):
        with connection() as c:
            gate.wait(timeout=10)
            try:
                r=pay(c,d,'GENERAL',100,'race' if same_key else 'race'+str(i));c.commit();return r['payment_id']
            except psycopg.Error as e:
                c.rollback();assert 'CREDIT_INSUFFICIENT_CASH' in str(e);return None
    with ThreadPoolExecutor(max_workers=2) as pool:results=list(pool.map(worker,range(2)))
    if same_key:assert results[0]==results[1]
    else:assert sum(r is not None for r in results)==1
    with connection() as c:
        assert c.execute('SELECT count(*),sum(normal_paid+overdue_paid+principal_paid) FROM credit.finance_payment WHERE contract_id=%s',(d['contract'],)).fetchone()==(1,100)
        assert totals(c,d)[0:2]==(100,0)
