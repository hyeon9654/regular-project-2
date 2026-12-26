"""Invoice boundaries with isolated deterministic accrual fixtures; no cash movements."""
from datetime import timedelta
from decimal import Decimal,ROUND_DOWN
import pytest
import psycopg
from psycopg.rows import dict_row
from pg_runtime import connection
from test_drawdown import seed


@pytest.fixture
def billing_case():
    c=connection('credit_owner')
    today=c.execute("SELECT (clock_timestamp() AT TIME ZONE 'Asia/Seoul')::date").fetchone()[0]
    start=today-timedelta(days=70)
    d=seed(c,start=start)
    # Privileged synthetic accrual subledger fixtures only; the separately tested
    # production record_daily_interest path reconstructs actual ledger principal.
    c.execute("INSERT INTO credit.daily_interest SELECT %s,g::date,extract(doy FROM make_date(extract(year FROM g)::int,12,31))*10,.06,'NORMAL',"
              "extract(doy FROM make_date(extract(year FROM g)::int,12,31)),.6,clock_timestamp() FROM generate_series(%s::timestamp,%s::timestamp,interval '1 day') g",(d['contract'],start,today-timedelta(days=1)))
    c.execute('SET LOCAL ROLE fink_credit_app')
    try:yield c,d,start,today
    finally:c.rollback();c.close()


def bill(c,cid,day):
    with c.cursor(row_factory=dict_row) as q:
        q.execute('SELECT * FROM credit.finalize_interest_invoice(%s,%s)',(cid,day));return q.fetchone()


def test_monthly_exclusive_end_carry_and_replay(billing_case):
    c,d,start,today=billing_case
    first=c.execute("SELECT CASE WHEN extract(day FROM %s::date)<15 THEN date_trunc('month',%s::date)::date+14 ELSE (date_trunc('month',%s::date)+interval '1 month')::date+14 END",(start,start,start)).fetchone()[0]
    carry=Decimal(0);period=start
    for due in [first,c.execute("SELECT (%s::date+interval '1 month')::date",(first,)).fetchone()[0]]:
        inv=bill(c,d['contract'],due);amount=Decimal((due-period).days)*Decimal('.6')+carry
        assert inv['normal_due']==amount.to_integral_value(rounding=ROUND_DOWN)
        carry=amount-inv['normal_due'];assert inv['normal_carry_out']==carry
        assert inv['collection_state']=='LATE_BILLING_REVIEW'
        assert bill(c,d['contract'],due)==inv
        assert c.execute('SELECT count(*) FROM credit.invoice_accrual WHERE invoice_id=%s',(inv['invoice_id'],)).fetchone()[0]==(due-period).days
        period=due
    assert c.execute('SELECT count(*),count(DISTINCT business_date) FROM credit.invoice_accrual WHERE contract_id=%s',(d['contract'],)).fetchone()[0]==(period-start).days


def test_missing_daily_accrual_blocks_invoice_and_does_not_claim_partial_period(billing_case):
    c,d,start,today=billing_case
    # Wrong next due cannot skip a month, regardless of whether data exists.
    with pytest.raises(psycopg.Error,match='CREDIT_INVOICE_NOT_READY'):
        with c.transaction():bill(c,d['contract'],today+timedelta(days=30))
    fresh=seed_owner_with_no_accrual(c,today)
    due=c.execute("SELECT date_trunc('month',start_date)::date+14 FROM credit.loan_contract WHERE contract_id=%s",(fresh['contract'],)).fetchone()[0]
    with pytest.raises(psycopg.Error,match='CREDIT_BILLING_BLOCKED'):
        with c.transaction():bill(c,fresh['contract'],due)


def seed_owner_with_no_accrual(c,today):
    c.execute('RESET ROLE')
    start=(today-timedelta(days=70)).replace(day=1)
    d=seed(c,start=start);c.execute('SET LOCAL ROLE fink_credit_app')
    return d
