"""Process rules of start.py with small stand-in workers. service_check.py repeats them on the real ones."""
import os
import threading
import time
from unittest import TestCase
from unittest.mock import patch

import fakeredis
from redis.exceptions import ConnectionError as RedisDown

import job_worker
import worker_supervisor
from worker_supervisor import Worker, no_other_job_worker, planned_workers


def finish(worker, seconds=20):
    worker.thread.start()
    worker.thread.join(seconds)
    return not worker.thread.is_alive()


class SupervisorTest(TestCase):
    def setUp(self):
        self.stop = threading.Event()
        self.addCleanup(self.stop.set)

    def plan(self, **env):
        base = {"AI_JOBS_REDIS_URL": "redis://127.0.0.1:1/0", "FDS_SHADOW_ENABLED": "", "AI_WORKERS_AUTOSTART": "true"}
        with patch.dict(os.environ, {**base, **env}):
            return [w.name for w in planned_workers(self.stop)]

    def test_settings_choose_the_workers(self):
        self.assertEqual(self.plan(), ["job_worker"])
        self.assertEqual(self.plan(FDS_SHADOW_ENABLED="true"), ["job_worker", "shadow_worker"])
        self.assertEqual(self.plan(FDS_SHADOW_ENABLED="true", AI_WORKERS_AUTOSTART="false"), [])
        self.assertEqual(self.plan(FDS_SHADOW_ENABLED="true", AI_JOBS_REDIS_URL=""), [])
        self.assertEqual(self.plan(AI_JOBS_REDIS_URL="redis://example.com:6379"), [])

    def test_crash_loop_ends(self):
        with patch.object(worker_supervisor, "RESTART_DELAYS", (0, 0)), self.assertLogs("workers") as logs:
            self.assertTrue(finish(Worker("x", ["-c", "raise SystemExit(1)"], self.stop)))
        text = " ".join(logs.output)
        self.assertEqual(text.count("started (pid"), 3)
        self.assertIn("stays off", text)

    def test_wrong_setting_and_switched_off_are_not_restarted(self):
        for code in (0, 2):
            with self.assertLogs("workers") as logs:
                self.assertTrue(finish(Worker("x", ["-c", f"raise SystemExit({code})"], self.stop)))
            self.assertEqual(" ".join(logs.output).count("started (pid"), 1)

    def test_worker_that_ignores_the_request_is_ended(self):
        worker = Worker("x", ["-c", "import time; time.sleep(60)"], self.stop, stop_by_stdin=True, grace=0.5)
        with self.assertLogs("workers"):
            worker.thread.start()
            time.sleep(1)
            self.stop.set()
            worker.thread.join(10)
        self.assertIsNotNone(worker.process.returncode)

    def test_second_job_worker_waits_for_the_first(self):
        redis = fakeredis.FakeRedis(decode_responses=True)
        redis.set(job_worker.HEALTH_KEY, "ok", ex=15)
        with patch.object(job_worker, "redis_connection", return_value=redis), self.assertLogs("workers"):
            ready, result = no_other_job_worker("unused"), []
            waiting = threading.Thread(target=lambda: result.append(ready(self.stop)))
            waiting.start()
            time.sleep(0.3)
            self.assertEqual(result, [])
            redis.pexpire(job_worker.HEALTH_KEY, 5000)  # no renewal for ten seconds
            waiting.join(5)
        self.assertEqual(result, [True])

    def test_unreachable_redis_waits_without_starting(self):
        redis = fakeredis.FakeRedis()
        with (patch.object(job_worker, "redis_connection", return_value=redis), self.assertLogs("workers") as logs,
              patch.object(redis, "pttl", side_effect=RedisDown("private"))):
            result = []
            waiting = threading.Thread(target=lambda: result.append(no_other_job_worker("unused")(self.stop)))
            waiting.start()
            time.sleep(0.3)
            self.stop.set()
            waiting.join(5)
        self.assertEqual(result, [False])
        self.assertNotIn("private", " ".join(logs.output))
