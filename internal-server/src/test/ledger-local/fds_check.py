"""Actual disposable Redis contract for the production AiJobs/FdsClient path.
The financial engine's existing approved fixture is used only to seed a prior committed result.
No FDS response is treated as authorization.
"""
import hashlib
import json
import os
from pathlib import Path
import subprocess
import sys
import time
from uuid import UUID

from redis_fixture import isolated_redis

ROOT = Path(__file__).resolve().parent.parents[3]
sys.path.insert(0, str(ROOT / 'ai-server'))
from job_worker import JobQueue


def exercise_fds(sql, internal, external, free_port, start_edge, customer, call_core, http, core_posts, approved_edge):
    path = '/api/customer/transfers'
    checks = 0
    def expect(actual, expected, label):
        nonlocal checks
        if actual != expected:
            raise AssertionError(f'{label}: expected {expected!r}, got {actual!r}')
        checks += 1
    def receipt(number):
        return sql(external, f"SELECT t.status, t.result_tx_no IS NULL, t.processed_at IS NULL, i.rejection IS NULL FROM transfer t JOIN transfer_intent i USING(request_no) WHERE request_no='{number}'")
    def snapshot():
        return sql(internal, "SELECT (SELECT count(*) FROM ledger),(SELECT count(*) FROM ledger_request_link),(SELECT balance_after FROM ledger WHERE account_id=1 ORDER BY entry_id DESC LIMIT 1)")
    def dispatch(number):
        return sql(external, f"SELECT dispatch_stage,coalesce(fds_failure,'NULL') FROM transfer_intent WHERE request_no='{number}'")
    def key(number):
        identifier = str(UUID(bytes=hashlib.md5(number.encode()).digest(), version=3))
        return 'ai:jobs:fds:job:' + identifier
    pending = '처리중|t|t|t'
    with isolated_redis() as server:
        redis = server.client
        edge = free_port()
        start_edge(edge, server.url)
        def post(number, amount=2, request_type='이체'):
            body = dict(requestNo=number, accountId=1, requestType=request_type, amount=amount)
            if request_type == '이체':
                body['toAccountNo'] = '110-2000'
            return http(edge, 'POST', path, body, customer)
        before, posts_before = snapshot(), len(core_posts)
        number = 'RQ-FDS-HOLD'
        status, body = post(number)
        expect((status, body.get('code')), (503, 'FDS_PENDING'), 'first Java enqueue')
        expect(json.loads(redis.hget(key(number), 'payload')), {'requestNo': number, 'amount': '2'}, 'exact canonical payload')
        expect(redis.llen('ai:jobs:fds:ready'), 1, 'one queued request')
        expect(post(number)[1].get('code'), 'FDS_PENDING', 'same input lookup')
        expect(redis.llen('ai:jobs:fds:ready'), 1, 'duplicate submission did not enqueue twice')
        expect(post(number, 3)[1].get('code'), 'REQUEST_CONFLICT', 'original mismatch')
        expect(receipt(number), pending, 'receipt remains pending')
        queue = JobQueue(redis, 'fds')
        claimed = queue.claim('fixture-lease')
        expect(claimed[1], redis.hget(key(number), 'payload'), 'Python receives Java payload')
        expect(post(number)[1].get('code'), 'FDS_PENDING', 'running job is pending')
        result = json.dumps(dict(requestNo=number, status='not_evaluated', riskScore=None))
        expect(queue.update(claimed[0], 'fixture-lease', 'SUCCEEDED', result), 1, 'Python fenced completion')
        expect(post(number)[1].get('code'), 'FDS_PENDING', 'unevaluated does not approve')
        expect(0 < redis.ttl(key(number)) <= 86400, True, 'FDS result retained for 24h')
        expect(redis.llen('ai:jobs:fds:ready'), 0, 'completed result is reused')

        # Exercise the real job_worker.py entry point and its real not_evaluated predictor.
        worker_env = {k:v for k,v in os.environ.items() if not k.startswith(('AI_', 'MARKET_', 'SERVER1_', 'LANGSMITH_'))}
        worker_env.update(AI_JOBS_REDIS_URL=server.url)
        worker = subprocess.Popen([sys.executable, str(ROOT/'ai-server/job_worker.py')],
            cwd=ROOT/'ai-server', env=worker_env, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
            creationflags=subprocess.CREATE_NO_WINDOW if os.name == 'nt' else 0)
        try:
            live = 'RQ-FDS-WORKER'
            expect(post(live)[1].get('code'), 'FDS_PENDING', 'live worker enqueue')
            for _ in range(100):
                if redis.hget(key(live), 'status') == 'SUCCEEDED': break
                if worker.poll() is not None: raise RuntimeError('AI worker exited unexpectedly')
                time.sleep(.1)
            expect(redis.hget(key(live), 'status'), 'SUCCEEDED', 'real Python worker completed')
            expect(json.loads(redis.hget(key(live), 'result')), dict(requestNo=live, status='not_evaluated', riskScore=None), 'real predictor result')
            expect(post(live)[1].get('code'), 'FDS_PENDING', 'real result still holds financial transfer')
        finally:
            worker.terminate(); worker.wait(timeout=15)

        # Malformed, failed and unevaluated-with-score fixtures are never approvals.
        for suffix, status, result in [
            ('MISMATCH', 'SUCCEEDED', {'requestNo':'RQ-other','status':'not_evaluated','riskScore':None}),
            ('UNKNOWN', 'SUCCEEDED', {'status':'unknown'}),
            ('INVALID', 'SUCCEEDED', None),
            ('SCORE', 'SUCCEEDED', {'status':'not_evaluated','riskScore':0}),
            ('FAILED', 'FAILED', None),
        ]:
            number = 'RQ-FDS-' + suffix
            expect(post(number)[1].get('code'), 'FDS_PENDING', suffix+' initial enqueue')
            if isinstance(result, dict) and 'requestNo' not in result: result['requestNo'] = number
            redis.hset(key(number), mapping={'status':status,'result':json.dumps(result) if result is not None else '{'})
            expect(post(number)[1].get('code'), 'FDS_UNAVAILABLE', suffix+' fails closed')
            expect(receipt(number), pending, suffix+' not rejected')
            expect(dispatch(number), 'NOT_SENT|FDS_UNAVAILABLE', suffix+' never dispatched')
        expect(snapshot(), before, 'all incomplete/invalid FDS leave DB2 unchanged')
        expect(len(core_posts), posts_before, 'no ledger HTTP POST from pending FDS')

        # Recovery of a previously committed financial request must not run a new FDS or debit.
        number = 'RQ-FDS-PRIOR'
        sql(external, f"INSERT INTO transfer(request_no,account_id,request_type,amount,status,created_at) VALUES('{number}',1,'출금',2,'처리중',CURRENT_TIMESTAMP); INSERT INTO transfer_intent(request_no,member_id) VALUES('{number}',7)")
        expect(call_core(dict(requestNo=number,accountId=1,requestType='출금',amount=2))[0], 200, 'prior committed core fixture')
        after_prior = snapshot()
        expect(post(number, request_type='출금')[1].get('status'), '완료', 'prior result recovered independently of FDS')
        expect(redis.exists(key(number)), 0, 'no FDS enqueue for prior result')
        expect(snapshot(), after_prior, 'recovery does not debit twice')
        expect(post('RQ-W',100,request_type='출금')[1].get('status'), '완료', 'completed request replay')
        server.stop()
        status, body = post('RQ-FDS-DOWN')
        expect((status,body.get('code')), (503,'FDS_UNAVAILABLE'), 'Redis connection failure')
        expect(receipt('RQ-FDS-DOWN'), pending, 'Redis outage keeps pending')
        expect(dispatch('RQ-FDS-DOWN'), 'NOT_SENT|FDS_UNAVAILABLE', 'Redis outage preserves unsent stage')
        expect(snapshot(), after_prior, 'Redis outage leaves DB2 unchanged')
        expect(len(core_posts), posts_before, 'no financial HTTP POST after queue failure')
    print('FDS real Redis/Java/Python worker checked; no approved result was synthesized', flush=True)
    return checks
