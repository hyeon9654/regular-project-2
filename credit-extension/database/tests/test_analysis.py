"""Analysis state writes are isolated from finance; actual PG races and permissions."""
from uuid import uuid4
from concurrent.futures import ThreadPoolExecutor
import threading
import pytest
import psycopg
from psycopg.types.json import Jsonb
from pg_runtime import connection
from test_drawdown import seed,call,totals

def create(c,d,key='analysis'):
    return c.execute("SELECT job_id FROM credit.create_analysis(%s,%s,(clock_timestamp() AT TIME ZONE 'Asia/Seoul')::date,%s)",(d['member'],d['contract'],key)).fetchone()[0]

def test_analysis_read_scope_actual_counts_and_no_financial_writes():
    c=connection('credit_owner')
    try:
        d=seed(c);call(c,d,10,'one');call(c,d,20,'two');before=totals(c,d);c.execute('SET LOCAL ROLE fink_credit_app')
        jid=create(c,d)
        snapshot=c.execute('SELECT snapshot FROM credit.analysis_job WHERE job_id=%s',(jid,)).fetchone()[0]
        assert snapshot['records'][-1]['draw_count']==2 and snapshot['records'][-1]['draw']==30
        assert create(c,d)==jid and totals(c,d)==before
        with pytest.raises(psycopg.errors.InsufficientPrivilege):
            with c.transaction():c.execute("UPDATE credit.analysis_job SET status='FAILED' WHERE job_id=%s",(jid,))
        with pytest.raises(psycopg.Error,match='CREDIT_FORBIDDEN'):
            with c.transaction():c.execute('SELECT * FROM credit.create_analysis(%s,%s,current_date,\'bad\')',(uuid4(),d['contract']))
    finally:c.rollback();c.close()

def test_result_binding_lease_and_success_immutability():
    c=connection('credit_owner')
    try:
        d=seed(c);c.execute('SET LOCAL ROLE fink_credit_app');jid=create(c,d);token=uuid4()
        assert c.execute('SELECT credit.claim_analysis(%s,%s)',(jid,token)).fetchone()==(True,)
        assert c.execute('SELECT credit.claim_analysis(%s,%s)',(jid,uuid4())).fetchone()==(False,)
        day=c.execute('SELECT as_of FROM credit.analysis_job WHERE job_id=%s',(jid,)).fetchone()[0]
        r=dict(contract_id=str(uuid4()),as_of=day.isoformat(),band='INSUFFICIENT',score=None,model_version='test-only')
        with pytest.raises(psycopg.Error,match='CREDIT_ANALYSIS_RESULT_REJECTED'):
            with c.transaction():c.execute('SELECT credit.finish_analysis(%s,%s,%s,NULL)',(jid,token,Jsonb(r)))
        r['contract_id']=str(d['contract']);c.execute('SELECT credit.finish_analysis(%s,%s,%s,NULL)',(jid,token,Jsonb(r)))
        c.execute("SELECT credit.finish_analysis(%s,%s,NULL,'ANALYSIS_FAILED')",(jid,uuid4()))
        assert c.execute('SELECT status,result->>\'analysis_id\' FROM credit.analysis_job WHERE job_id=%s',(jid,)).fetchone()==('SUCCEEDED',str(jid))
    finally:c.rollback();c.close()

def test_separate_connection_duplicate_request_and_claim():
    with connection('credit_owner') as c:d=seed(c)
    gate=threading.Barrier(2)
    def worker(_):
        with connection() as c:
            gate.wait(timeout=10);jid=create(c,d,'parallel');claimed=c.execute('SELECT credit.claim_analysis(%s,%s)',(jid,uuid4())).fetchone()[0];c.commit();return jid,claimed
    with ThreadPoolExecutor(max_workers=2) as pool:rows=list(pool.map(worker,range(2)))
    assert rows[0][0]==rows[1][0] and sum(r[1] for r in rows)==1
