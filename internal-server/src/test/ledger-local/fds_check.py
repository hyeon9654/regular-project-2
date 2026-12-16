"""Disposable Redis contract and opt-in replay through the saved presentation model."""
import hashlib
import json
import os
from pathlib import Path
import subprocess
import sys
from tempfile import TemporaryDirectory
import time
from uuid import UUID

from redis_fixture import isolated_redis

ROOT = Path(__file__).resolve().parent.parents[3]
sys.path.insert(0, str(ROOT / 'ai-server'))
from job_worker import JobQueue


def exercise_fds(sql, internal, external, free_port, start_edge, customer, call_core,
                 http, core_posts, model_env, hold_transfer_lock, seed_account):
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
        def post(number, amount=2, account=1):
            return http(edge, 'POST', path, dict(requestNo=number, accountId=account, requestType='출금', amount=amount), customer)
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
        expect(post(number)[1].get('code'), 'FDS_UNAVAILABLE', 'unevaluated does not approve')
        expect(0 < redis.ttl(key(number)) <= 86400, True, 'FDS result retained for 24h')
        expect(redis.llen('ai:jobs:fds:ready'), 0, 'completed result is reused')

        worker_env = {k:v for k,v in os.environ.items() if not k.startswith(('FDS_', 'AI_', 'MARKET_', 'SERVER1_', 'LANGSMITH_'))}
        worker_env.update(AI_JOBS_REDIS_URL=server.url, FDS_ENABLED='false')
        worker = subprocess.Popen([sys.executable, str(ROOT/'ai-server/job_worker.py')],
            cwd=ROOT/'ai-server', env=worker_env, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
            creationflags=subprocess.CREATE_NO_WINDOW if os.name == 'nt' else 0)
        try:
            live = 'RQ-FDS-WORKER'
            expect(post(live)[1].get('code'), 'FDS_PENDING', 'live worker enqueue')
            for _ in range(100):
                if redis.hget(key(live), 'status') == 'FAILED': break
                if worker.poll() is not None: raise RuntimeError('AI worker exited unexpectedly')
                time.sleep(.1)
            expect(redis.hget(key(live), 'status'), 'FAILED', 'disabled Python model fails the job')
            expect(post(live)[1].get('code'), 'FDS_UNAVAILABLE', 'disabled model holds transfer')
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
        expect(post(number)[1].get('status'), '완료', 'prior result recovered independently of FDS')
        expect(redis.exists(key(number)), 0, 'no FDS enqueue for prior result')
        expect(snapshot(), after_prior, 'recovery does not debit twice')
        expect(post('RQ-W',100)[1].get('status'), '완료', 'completed request replay')
        if model_env:
            from unittest.mock import patch
            from fastapi.testclient import TestClient
            from start import app

            sql(internal, """
                INSERT INTO account(account_id, member_id, account_no, password_hash, created_at)
                OVERRIDING SYSTEM VALUE VALUES
                    (501,7,'910-000-000501','unused',CURRENT_TIMESTAMP),
                    (502,7,'910-000-000502','unused',CURRENT_TIMESTAMP);
                INSERT INTO ledger(tx_no,account_id,entry_type,amount,balance_after,created_at)
                VALUES ('TX-FDS-BASE',501,'입금',500,500,CURRENT_TIMESTAMP),
                       ('TX-FDS-BASE-502',502,'입금',2000000,2000000,CURRENT_TIMESTAMP);
            """)
            seed_account(501)
            seed_account(502)
            normal, anomaly = 'RQ-FDS-NORMAL', 'RQ-FDS-DETECTED'
            with TemporaryDirectory(prefix='fink-missing-model-') as directory:
                source_manifest = Path(model_env['FDS_MODEL_MANIFEST'])
                manifest = json.loads(source_manifest.read_text(encoding='utf-8'))
                source_config = source_manifest.parent / manifest['research_config']
                config = json.loads(source_config.read_text(encoding='utf-8'))
                config['models'][manifest['candidate']]['path'] = 'models/missing.txt'
                config_path = Path(directory) / 'config' / 'model_config.json'
                config_path.parent.mkdir()
                config_path.write_text(json.dumps(config), encoding='utf-8')
                manifest['research_config'] = 'config/model_config.json'
                manifest_path = Path(directory) / 'manifest.json'
                manifest_path.write_text(json.dumps(manifest), encoding='utf-8')
                with patch.dict(os.environ, {**model_env, 'FDS_MODEL_MANIFEST': str(manifest_path)}):
                    with TestClient(app) as ai:
                        expect(ai.get('/fds/health').status_code, 503, 'missing model readiness')
                        expect(ai.post('/predict', json={'requestNo': normal, 'amount': 2}).status_code, 503,
                               'missing model prediction')
            with patch.dict(os.environ, model_env), TestClient(app) as ai:
                expect(ai.get('/fds/health').json(), {'status': 'ready'}, 'real model readiness')
                expect(ai.post('/predict', json={'requestNo': normal}).status_code, 422, 'missing amount')
                expect(ai.post('/predict', json={'requestNo': normal, 'amount': -1}).status_code, 422,
                       'invalid amount')
                expect(ai.post('/predict', json={'requestNo': normal, 'amount': 2}).status_code, 503,
                       'missing database request')
                expect(post(normal, account=501)[1].get('code'), 'FDS_PENDING', 'real normal request enqueued')
                direct = ai.post('/predict', json={'requestNo': normal, 'amount': '2'})
                expect(direct.status_code, 200, 'direct inference on pending request')
                expect(direct.json()['isAnomaly'], False, 'direct inference normal outcome')
                with hold_transfer_lock():
                    expect(ai.post('/predict', json={'requestNo': normal, 'amount': 2}).status_code, 503,
                           'history lookup timeout fails closed')
                expect(post(anomaly, 1_000_000, 502)[1].get('code'), 'FDS_PENDING', 'real anomaly request enqueued')
            worker = subprocess.Popen([sys.executable, str(ROOT/'ai-server/job_worker.py')],
                                      cwd=ROOT/'ai-server', env={**worker_env, **model_env},
                                      stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
                                      creationflags=subprocess.CREATE_NO_WINDOW if os.name == 'nt' else 0)
            try:
                results = {}
                for number, flagged in ((normal, False), (anomaly, True)):
                    for _ in range(150):
                        if redis.hget(key(number), 'status') in {'SUCCEEDED', 'FAILED'}:
                            break
                        if worker.poll() is not None:
                            raise RuntimeError('AI model worker exited unexpectedly')
                        time.sleep(.1)
                    expect(redis.hget(key(number), 'status'), 'SUCCEEDED', number + ' actual model ran')
                    results[number] = json.loads(redis.hget(key(number), 'result'))
                    expect(results[number]['isAnomaly'], flagged, number + ' actual decision')
                    print(f"{number} score={results[number]['riskScore']:.12f} "
                          f"threshold={results[number]['threshold']:.12f}", flush=True)
                expect(results[normal]['riskScore'], direct.json()['riskScore'], 'FastAPI and worker agree')
                posts_before_decisions = len(core_posts)
                status, body = post(normal, account=501)
                expect((status, body.get('code')), (200, None), 'normal request posted')
                expect(post(normal, account=501)[1].get('status'), '완료', 'normal replay')
                expect(sql(internal, "SELECT count(*), min(balance_after) FROM ledger WHERE account_id=501"),
                       '2|498', 'normal request debited exactly once')
                expect(post(anomaly, 1_000_000, 502)[1].get('code'), 'FDS_DETECTED', 'anomaly rejected')
                expect(post(anomaly, 1_000_000, 502)[1].get('code'), 'FDS_DETECTED', 'anomaly replay')
                expect(receipt(anomaly), '거절|t|f|f', 'anomaly receipt marked rejected')
                expect(sql(external, "SELECT count(*) FROM incident WHERE detection_rule LIKE 'FDS:%'"), '1',
                       'exactly one incident')
                expect(sql(external, "SELECT count(*) FROM progress WHERE stage='탐지'"), '1',
                       'exactly one detection progress entry')
                expect(sql(external, "SELECT count(*) FROM notification WHERE member_id=7 AND type='탐지'"),
                       '1', 'exactly one customer notification')
                status, incidents = http(edge, 'GET', '/api/customer/incidents', None, customer)
                expect(status, 200, 'customer incident API succeeded')
                expect([item['status'] for item in incidents], ['거절'], 'customer incident contains detection')
                status, notifications = http(edge, 'GET', '/api/customer/notifications', None, customer)
                expect(status, 200, 'customer notification API succeeded')
                expect([item['type'] for item in notifications], ['탐지'], 'customer sees detection notification')
                expect(sql(internal, "SELECT count(*), min(balance_after) FROM ledger WHERE account_id=502"),
                       '1|2000000', 'funded account has no debit for the rejected transaction')
                expect(len(core_posts), posts_before_decisions + 1, 'only the normal request reached the core')
            finally:
                worker.terminate(); worker.wait(timeout=15)
        before_redis_outage = snapshot()
        posts_before_outage = len(core_posts)
        server.stop()
        status, body = post('RQ-FDS-DOWN')
        expect((status,body.get('code')), (503,'FDS_UNAVAILABLE'), 'Redis connection failure')
        expect(receipt('RQ-FDS-DOWN'), pending, 'Redis outage keeps pending')
        expect(dispatch('RQ-FDS-DOWN'), 'NOT_SENT|FDS_UNAVAILABLE', 'Redis outage preserves unsent stage')
        expect(snapshot(), before_redis_outage, 'Redis outage leaves DB2 unchanged')
        expect(len(core_posts), posts_before_outage, 'no financial HTTP POST after queue failure')
    print('FDS real Redis/Java/Python worker checked; no approved result was synthesized', flush=True)
    return checks
