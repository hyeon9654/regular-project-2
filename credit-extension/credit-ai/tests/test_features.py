from credit_ai.features import extract,summarize
from credit_ai.train import simulate
from datetime import date
import numpy as np
import pytest

def test_future_excluded_missing_distinct_from_zero_and_duplicate_refused():
    rows=[dict(date='2026-01-01',limit=1000000,principal=0),dict(date='2026-02-01',limit=1000000,principal=900000)]
    f=extract(rows,'2026-01-01','2026-12-31')
    assert f['principal']==0 and f['cash_in'] is None and f['draw_total'] is None and f['observed_days']==1
    assert summarize(f)['data_sufficiency']=='INSUFFICIENT'
    with pytest.raises(ValueError):extract(rows+rows[:1],'2026-01-01','2026-12-31')

def test_simulator_is_reproducible_with_disjoint_customer_identity():
    a=simulate(610,20,date(2022,1,1),0);b=simulate(610,20,date(2022,1,1),0)
    assert np.array_equal(a[0],b[0],equal_nan=True) and np.array_equal(a[1],b[1])
    c=simulate(611,20,date(2024,1,1),10000)
    assert not set(a[2])&set(c[2])

def test_actual_event_counts_and_redraw_are_not_amount_or_active_day_counts():
    rows=[dict(date='2026-01-01',limit=1000000,principal=100,repay=20,repay_count=2,draw=0,draw_count=0),
          dict(date='2026-01-02',limit=1000000,principal=160,repay=0,repay_count=0,draw=60,draw_count=3)]
    f=extract(rows,'2026-01-02','2027-01-01')
    assert (f['draw_count'],f['mean_draw'],f['repay_count'],f['mean_repay'],f['redraw_count'])==(3,20,2,10,3)
