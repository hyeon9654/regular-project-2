"""Queue and worker rules on fakeredis. test_real_redis.py repeats the critical ones on a server."""
import json
import os
import threading
import time
from unittest import TestCase
from unittest.mock import Mock, patch

import fakeredis
from redis.exceptions import ConnectionError as RedisDown

from hybrid_fds import shadow_worker
from hybrid_fds.runtime import ShadowRuntime
from hybrid_fds.shadow_queue import (ACCEPTED, DUPLICATE, FULL, MAX_ATTEMPTS, MAX_PAYLOAD_BYTES, OVERSIZE,
                                     PAYLOAD_SECONDS, RESULT_SECONDS, ShadowQueue)
from hybrid_fds.shadow_worker import MAX_DEFERS, V2Results, enabled, process_one

from .support import JOB, shadow_payload, v2_result


class QueueCase(TestCase):
    def connect(self):
        return fakeredis.FakeRedis(decode_responses=True)

    def setUp(self):
        self.redis = self.connect()
        self.queue = ShadowQueue(self.redis, max_waiting=3)
        self.results = V2Results(self.redis)
        self.runtime = ShadowRuntime()

    def submit(self, job_id=JOB):
        return self.queue.submit(job_id, json.dumps(shadow_payload(job_id)))

    def finish_v2(self, job_id=JOB, status="SUCCEEDED", **values):
        self.redis.hset(self.results.prefix + job_id,
                        mapping={"status": status, "result": json.dumps(v2_result(**values))})

    def run_one(self):
        return process_one(self.queue, self.results, self.runtime)

    def stored(self, job_id=JOB):
        raw = self.redis.get(self.queue.result_prefix + job_id)
        return raw and json.loads(raw)

    def expire_leases(self):
        for job_id in self.redis.zrange(self.queue.leases, 0, -1):
            self.redis.zadd(self.queue.leases, {job_id: 0})


class WorkerTest(QueueCase):
    def test_result_is_stored_once_and_payload_is_removed(self):
        self.finish_v2()
        before = self.redis.hgetall(self.results.prefix + JOB)
        self.assertEqual(self.submit(), ACCEPTED)
        self.assertEqual(self.submit(), DUPLICATE)
        self.assertLessEqual(self.redis.ttl(self.queue.job_prefix + JOB), PAYLOAD_SECONDS)
        self.assertGreater(self.redis.ttl(self.queue.job_prefix + JOB), 0)
        self.assertTrue(self.run_one())
        self.assertEqual(self.stored()["state"], "COMPLETED")
        self.assertFalse(self.redis.exists(self.queue.job_prefix + JOB))
        self.assertTrue(0 < self.redis.ttl(self.queue.result_prefix + JOB) <= RESULT_SECONDS)
        self.assertEqual(self.submit(), DUPLICATE)
        self.assertFalse(self.run_one())
        self.assertEqual(self.redis.hgetall(self.results.prefix + JOB), before)

    def test_result_of_another_request_is_refused(self):
        self.finish_v2(request_no="other")
        self.submit()
        self.run_one()
        self.assertEqual((self.stored()["state"], self.stored()["reason"]), ("INVALID", "V2_REQUEST_MISMATCH"))

    def test_payload_of_another_job_is_refused(self):
        self.finish_v2()
        self.queue.submit(JOB, json.dumps(shadow_payload("another-job")))
        self.run_one()
        self.assertEqual(self.stored()["reason"], "JOB_ID_MISMATCH")

    def test_full_and_oversize_are_dropped(self):
        self.assertEqual([self.submit(f"job-{i}") for i in range(4)], [ACCEPTED] * 3 + [FULL])
        self.assertFalse(self.redis.exists(self.queue.job_prefix + "job-3"))
        self.assertEqual(self.queue.submit("big", "x" * (MAX_PAYLOAD_BYTES + 1)), OVERSIZE)
        self.queue.claim("busy")
        self.assertEqual(self.submit("job-4"), FULL)  # a running job still counts

    def test_waits_for_v2_and_then_gives_up(self):
        self.finish_v2(status="RUNNING")
        self.submit()
        for _ in range(MAX_ATTEMPTS + 2):
            self.assertTrue(self.run_one())
            self.assertIsNone(self.stored())
            self.assertFalse(self.run_one())  # deferred, not spinning
            self.expire_leases()
        self.redis.hset(self.queue.job_prefix + JOB, "defers", MAX_DEFERS)
        self.run_one()
        self.assertEqual((self.stored()["state"], self.stored()["reason"]), ("V2_UNAVAILABLE", "RUNNING"))

    def test_failed_or_missing_v2_is_not_a_finding(self):
        self.finish_v2(status="FAILED")
        self.submit()
        self.submit("missing")
        self.run_one()
        self.run_one()
        self.assertEqual(self.stored()["reason"], "FAILED")
        self.assertEqual(self.stored("missing")["reason"], "NOT_FOUND")

    def test_unreachable_fds_redis_defers(self):
        self.results.redis = Mock(hmget=Mock(side_effect=RedisDown("private")))
        self.submit()
        self.assertTrue(self.run_one())
        self.assertIsNone(self.stored())

    def test_lost_lease_is_fenced_and_retried_once(self):
        self.finish_v2()
        self.submit()
        self.assertEqual(self.queue.claim("old")[0], JOB)
        self.expire_leases()
        self.assertEqual(self.queue.claim("new")[0], JOB)
        self.assertEqual(self.queue.complete(JOB, "old", {"state": "COMPLETED"}), 0)
        self.assertEqual(self.queue.complete(JOB, "new", {"state": "COMPLETED", "by": "new"}), 1)
        self.assertEqual(self.stored()["by"], "new")

    def test_crash_loop_ends(self):
        self.submit()
        for _ in range(MAX_ATTEMPTS):
            self.assertIsNotNone(self.queue.claim("crash"))
            self.expire_leases()
        self.assertIsNone(self.queue.claim("next"))
        self.assertEqual(self.stored()["state"], "ABANDONED")

    def test_expired_payload_is_skipped(self):
        self.submit("gone")
        self.redis.delete(self.queue.job_prefix + "gone")
        self.finish_v2()
        self.submit()
        self.assertTrue(self.run_one())
        self.assertEqual(self.stored()["state"], "COMPLETED")
        self.assertEqual(self.redis.hget(self.queue.stats, "expired"), "1")

    def test_only_one_worker_is_active_and_the_next_takes_over(self):
        self.assertTrue(self.queue.present("first"))
        self.assertTrue(self.queue.present("first"))
        self.assertFalse(self.queue.present("second"))
        self.assertTrue(0 < self.redis.ttl(self.queue.worker) <= 15)
        self.assertEqual(self.queue.leave("second"), 0)
        self.assertEqual(self.queue.leave("first"), 1)
        self.assertTrue(self.queue.present("second"))

    def test_standby_worker_takes_no_job(self):
        self.finish_v2()
        self.submit()
        stop, active = threading.Event(), threading.Event()
        thread = threading.Thread(target=shadow_worker.poll,
                                  args=(self.queue, self.results, self.runtime, stop, active))
        thread.start()
        try:
            time.sleep(0.7)
            self.assertIsNone(self.stored())
            active.set()
            for _ in range(50):
                if self.stored():
                    break
                time.sleep(0.1)
            self.assertEqual(self.stored()["state"], "COMPLETED")
        finally:
            stop.set()
            thread.join()

    def test_result_time_is_configurable(self):
        self.queue = ShadowQueue(self.redis, result_seconds=120)
        self.finish_v2()
        self.submit()
        self.run_one()
        self.assertTrue(0 < self.redis.ttl(self.queue.result_prefix + JOB) <= 120)

    def test_logs_have_no_identifiers(self):
        self.finish_v2()
        self.submit()
        with self.assertLogs("hybrid_fds.shadow_worker", "INFO") as logs:
            self.run_one()
        for secret in (JOB, "demo-A", "71", "cp_"):
            self.assertNotIn(secret, " ".join(r.getMessage() for r in logs.records))


class StartupTest(TestCase):
    def test_disabled_by_default_without_connecting(self):
        for value in (None, "", "false", "1", "yes"):
            env = {} if value is None else {"FDS_SHADOW_ENABLED": value}
            with (patch.dict(os.environ, env), patch.object(shadow_worker, "load_dotenv"),
                  patch.object(shadow_worker, "redis_connection") as connect):
                if value is None:
                    os.environ.pop("FDS_SHADOW_ENABLED", None)
                self.assertFalse(enabled())
                shadow_worker.main()
                connect.assert_not_called()

    def test_existing_redis_is_reused_until_a_dedicated_one_is_set(self):
        shared, dedicated = "redis://127.0.0.1:1/0", "redis://127.0.0.1:2/0"
        for value, expected in (("", (shared, False)), (dedicated, (dedicated, True))):
            with (patch.dict(os.environ, {"AI_JOBS_REDIS_URL": shared, "FDS_SHADOW_REDIS_URL": value}),
                  patch.object(shadow_worker, "redis_connection", side_effect=lambda url: url)):
                queue, results, separate = shadow_worker.connections()
                self.assertEqual((queue.redis, separate), expected)
                self.assertEqual(results.redis, shared)

    def test_wrong_settings_end_without_a_restart(self):
        for change in ({"AI_JOBS_REDIS_URL": ""}, {"AI_JOBS_REDIS_URL": "redis://example.com:6379"},
                       {"FDS_SHADOW_RESULT_SECONDS": "5"}, {"FDS_SHADOW_RESULT_SECONDS": "x"}):
            env = {"FDS_SHADOW_ENABLED": "true", "AI_JOBS_REDIS_URL": "redis://127.0.0.1:1", **change}
            with patch.dict(os.environ, env), patch.object(shadow_worker, "load_dotenv"):
                self.assertEqual(shadow_worker.main(), 2)
