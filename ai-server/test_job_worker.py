import json
from pathlib import Path
import re
import threading
import unittest

import fakeredis

from job_worker import JobQueue, MAX_ATTEMPTS, process_one


# Load the Java producer's actual Lua script so the queue contract is exercised in both directions.
SOURCE = Path(__file__).resolve().parents[1] / (
    "external-server/src/main/java/external/ai/AiJobs.java"
)
SUBMIT = re.search(r'private static final String SUBMIT = """(.*?)""";',
                   SOURCE.read_text(encoding="utf-8"), re.DOTALL)[1]


class JobWorkerTest(unittest.TestCase):
    def setUp(self):
        self.redis = fakeredis.FakeRedis(decode_responses=True)
        self.fds = JobQueue(self.redis, "fds")
        self.market = JobQueue(self.redis, "market")

    def submit(self, queue, job_id, payload):
        return self.redis.eval(SUBMIT, 2, queue.job_prefix + job_id, queue.keys[0],
                               job_id, json.dumps(payload))

    def test_submission_is_idempotent_and_conflicts_leave_original_intact(self):
        self.assertEqual(self.submit(self.fds, "one", {"amount": 10}), 1)
        self.assertEqual(self.submit(self.fds, "one", {"amount": 10}), 0)
        self.assertEqual(self.submit(self.fds, "one", {"amount": 20}), -1)
        self.assertEqual(self.redis.llen(self.fds.keys[0]), 1)
        process_one(self.fds, lambda payload: payload)
        self.assertEqual(json.loads(self.redis.hget(self.fds.job_prefix + "one", "result")),
                         {"amount": 10})
        self.assertGreater(self.redis.ttl(self.fds.job_prefix + "one"), 0)
        self.assertIsNone(self.redis.hget(self.fds.job_prefix + "one", "payload"))
        self.assertEqual(self.submit(self.fds, "one", {"amount": 10}), 0)
        self.assertEqual(self.submit(self.fds, "one", {"amount": 20}), -1)

    def test_fds_and_market_workers_run_concurrently(self):
        self.submit(self.market, "active", {"runId": 41})
        self.submit(self.fds, "one", {"requestNo": "one"})
        self.submit(self.fds, "two", {"requestNo": "two"})
        finished_market = threading.Event()
        market_started = threading.Event()
        failed_market = []

        def market_handler(payload):
            market_started.set()
            if not finished_market.wait(3):
                failed_market.append(True)
            return payload

        worker = threading.Thread(target=process_one, args=(self.market, market_handler))
        worker.start()
        try:
            self.assertTrue(market_started.wait(2))
            self.assertTrue(process_one(self.fds, lambda payload: payload))
            self.assertEqual(self.redis.hget(self.market.job_prefix + "active", "status"), "RUNNING")
            self.assertEqual(self.redis.hget(self.fds.job_prefix + "one", "status"), "SUCCEEDED")
            self.assertEqual(self.redis.hget(self.fds.job_prefix + "two", "status"), "QUEUED")
        finally:
            finished_market.set()
            worker.join(timeout=3)
        self.assertFalse(worker.is_alive())
        self.assertFalse(failed_market)
        self.assertEqual(self.redis.hget(self.market.job_prefix + "active", "status"), "SUCCEEDED")
        self.assertEqual(self.redis.ttl(self.market.job_prefix + "active"), -1)

    def test_expired_lease_is_reclaimed_and_stale_result_is_fenced(self):
        self.submit(self.fds, "one", {"amount": 10})
        self.assertEqual(self.fds.claim("old")[2], 1)
        self.redis.zadd(self.fds.keys[1], {"one": 0})
        self.assertEqual(self.fds.update("one", "old", "SUCCEEDED", "{}"), 0)
        self.assertEqual(self.fds.claim("new")[2], 2)
        self.assertEqual(self.fds.update("one", "old", "SUCCEEDED", "{}"), 0)
        self.assertEqual(self.fds.update("one", "new", "SUCCEEDED", '{"ok":true}'), 1)
        self.assertEqual(self.redis.hget(self.fds.job_prefix + "one", "result"), '{"ok":true}')

    def test_errors_retry_and_exhaustion_remains_visible_until_ack(self):
        self.submit(self.market, "active", {"runId": 41})

        def fail(_):
            raise ValueError("synthetic failure")

        for _ in range(MAX_ATTEMPTS):
            self.assertTrue(process_one(self.market, fail))
        self.assertFalse(process_one(self.market, fail))
        self.assertEqual(self.redis.hget(self.market.job_prefix + "active", "status"), "FAILED")

    def test_repeated_worker_crashes_exhaust_attempts(self):
        self.submit(self.market, "active", {"runId": 41})
        for attempt in range(1, MAX_ATTEMPTS + 1):
            self.assertEqual(self.market.claim(str(attempt))[2], attempt)
            self.redis.zadd(self.market.keys[1], {"active": 0})
        self.assertIsNone(self.market.claim("replacement"))
        self.assertEqual(self.redis.hget(self.market.job_prefix + "active", "status"), "FAILED")
