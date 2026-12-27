"""Dedicated PostgreSQL only; historical reconstruction, immutable accruals and rates."""
from datetime import timedelta
from decimal import Decimal
import pytest
import psycopg
from pg_runtime import connection
from test_drawdown import seed,call
from test_workflow import principal


@pytest.fixture
def interest_case():
    c=connection('credit_owner')
    today=c.execute("SELECT (clock_timestamp() AT TIME ZONE 'Asia/Seoul')::date").fetchone()[0]
    d=seed(c,start=today-timedelta(days=10));staff=principal(c,'STAFF',True)
    c.execute('SET LOCAL ROLE fink_credit_app')
    try:yield c,d,staff,today
    finally:c.rollback();c.close()


def test_historical_close_not_current_principal_and_duplicate_is_immutable(interest_case):
    c,d,staff,today=interest_case;call(c,d,100000,'today')
    params=(d['contract'],today-timedelta(days=1),Decimal(0))
    first=c.execute('SELECT * FROM credit.record_daily_interest(%s,%s,%s)',params).fetchone()
    assert first[2]==0 and first[6]==0
    assert c.execute('SELECT * FROM credit.record_daily_interest(%s,%s,%s)',params).fetchone()==first
    with pytest.raises(psycopg.errors.InsufficientPrivilege):
        with c.transaction(): c.execute('UPDATE credit.daily_interest SET amount=1')
    c.execute('RESET ROLE')
    with pytest.raises(psycopg.Error,match='CREDIT_WORKFLOW_HISTORY_IMMUTABLE'):
        with c.transaction(): c.execute('DELETE FROM credit.daily_interest WHERE contract_id=%s',(d['contract'],))


def test_future_or_wrong_calculation_rejected(interest_case):
    c,d,staff,today=interest_case
    for day,amount,code in [(today,0,'DATE_REJECTED'),(today-timedelta(days=1),1,'CALCULATION_MISMATCH')]:
        with pytest.raises(psycopg.Error,match='CREDIT_INTEREST_'+code):
            with c.transaction(): c.execute('SELECT * FROM credit.record_daily_interest(%s,%s,%s)',(d['contract'],day,amount))


def test_rate_boundary_permission_and_component_identity(interest_case):
    c,d,staff,today=interest_case
    start=c.execute('SELECT start_date FROM credit.loan_contract WHERE contract_id=%s',(d['contract'],)).fetchone()[0]
    boundary=c.execute("SELECT (%s::date+interval '6 months')::date",(start,)).fetchone()[0]
    with pytest.raises(psycopg.Error,match='CREDIT_FORBIDDEN'):
        with c.transaction(): c.execute('SELECT credit.schedule_contract_rate(%s,%s,%s,.03,.02,.01,\'test\')',(d['member'],d['contract'],boundary))
    c.execute('SELECT credit.schedule_contract_rate(%s,%s,%s,.03,.02,.01,\'test\')',(staff,d['contract'],boundary))
    assert c.execute('SELECT annual_rate FROM credit.contract_rate_history WHERE contract_id=%s AND effective_date=%s',(d['contract'],boundary)).fetchone()==(Decimal('.04'),)
    with pytest.raises(psycopg.Error,match='CREDIT_RATE_DATE_REJECTED'):
        with c.transaction(): c.execute('SELECT credit.schedule_contract_rate(%s,%s,%s,.03,.02,0,\'test\')',(staff,d['contract'],boundary+timedelta(days=1)))


def test_database_half_even_matches_exact_ties():
    with connection('credit_owner') as c:
        assert c.execute('SELECT credit.interest_half_even(1,.0000000001825,365),credit.interest_half_even(1,.0000000005475,365)').fetchone()==(Decimal(0),Decimal('.000000000002'))
