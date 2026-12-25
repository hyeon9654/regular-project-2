"""Outage, restart and isolation checks on disposable loopback servers.

Skipped unless FDS_SHADOW_TEST_REDIS_EXE points to a redis-server executable.
"""
import json
import os
import socket
import subprocess
import sys
import tempfile
import time
from pathlib import Path
from unittest import TestCase, skipUnless

from redis import Redis
from redis.exceptions import RedisError

from hybrid_fds.runtime import ShadowRuntime
from hybrid_fds.shadow_queue import ACCEPTED, FULL, ShadowQueue
from hybrid_fds.shadow_worker import V2Results, process_one
from job_worker import JobQueue
from job_worker import process_one as process_fds
from test_job_worker import SUBMIT as FDS_SUBMIT

from . import test_worker
from .support import JOB, shadow_payload, v2_result

EXE = os.getenv("FDS_SHADOW_TEST_REDIS_EXE")
ROOT = Path(__file__).resolve().parents[2]


class Server:
    def __init__(self, folder, *options):
        with socket.socket() as probe:
            probe.bind(("127.0.0.1", 0))
            self.port = probe.getsockname()[1]
        self.folder, self.options, self.process = folder, options, None
        self.url = f"redis://127.0.0.1:{self.port}/0"
        self.client = Redis(port=self.port, decode_responses=True, socket_timeout=2, protocol=2)
        self.start()

    def start(self):
        self.process = subprocess.Popen(
            [EXE, "--port", str(self.port), "--bind", "127.0.0.1", "--save", "", "--appendonly", "no", *self.options],
            cwd=self.folder, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        wait_for(self.alive)

    def alive(self):
        try:
            return self.client.ping()
        except RedisError:
            return False

    def stop(self):
        self.process.kill()
        self.process.wait(10)
        self.client.connection_pool.disconnect()


def wait_for(check, seconds=15):
    end = time.monotonic() + seconds
    while time.monotonic() < end:
        value = check()
        if value:
            return value
        time.sleep(0.05)
    raise AssertionError("timed out")


class ServerCase(TestCase):
    def server(self, *options):
        folder = tempfile.TemporaryDirectory(ignore_cleanup_errors=True)
        self.addCleanup(folder.cleanup)
        server = Server(folder.name, *options)
        self.addCleanup(server.stop)
        return server

    def python(self, code, **env):
        process = subprocess.Popen([sys.executable, "-c", code], cwd=ROOT, stdout=subprocess.PIPE,
                                   stderr=subprocess.PIPE, text=True, encoding="utf-8",
                                   env={**os.environ, "PYTHONDONTWRITEBYTECODE": "1", **env})
        self.addCleanup(lambda: (process.kill(), process.communicate()))
        return process


@skipUnless(EXE, "needs a redis-server executable")
class RealQueueTest(ServerCase, test_worker.WorkerTest):
    """The same queue rules on the real Lua engine."""

    def connect(self):
        return self.server().client


@skipUnless(EXE, "needs a redis-server executable")
class RecoveryTest(ServerCase):
    def v2(self, client, job_id=JOB):
        client.hset("ai:jobs:fds:job:" + job_id, mapping={"status": "SUCCEEDED", "result": json.dumps(v2_result())})

    def worker(self, shadow, fds):
        return self.python("from hybrid_fds.shadow_worker import main; main()", FDS_SHADOW_ENABLED="true",
                           FDS_SHADOW_REDIS_URL=shadow.url, AI_JOBS_REDIS_URL=fds.url)

    def test_killed_worker_leaves_job_for_the_next_one(self):
        server = self.server()
        queue = ShadowQueue(server.client)
        self.v2(server.client)
        queue.submit(JOB, json.dumps(shadow_payload()))
        process = self.python(
            "import time,threading\nfrom unittest.mock import patch\nfrom hybrid_fds.runtime import ShadowRuntime\n"
            "from hybrid_fds.shadow_worker import main\n"
            "with patch.object(ShadowRuntime,'evaluate',lambda *a: time.sleep(60)): main()",
            FDS_SHADOW_ENABLED="true", FDS_SHADOW_REDIS_URL=server.url, AI_JOBS_REDIS_URL=server.url)
        wait_for(lambda: server.client.zcard(queue.leases))
        process.kill()
        process.wait(10)
        self.assertFalse(process_one(queue, V2Results(server.client), ShadowRuntime()))
        server.client.zadd(queue.leases, {JOB: 0})  # the 30 second lease is over
        self.worker(server, server)
        # The killed worker's own key lasts up to 15 seconds. The next worker starts after that.
        raw = wait_for(lambda: server.client.get(queue.result_prefix + JOB), 30)
        self.assertEqual(json.loads(raw)["state"], "COMPLETED")
        self.assertEqual(server.client.hget(queue.stats, "COMPLETED"), "1")

    def test_time_limit_ends_only_the_shadow_process(self):
        server = self.server()
        self.v2(server.client)
        ShadowQueue(server.client).submit(JOB, json.dumps(shadow_payload()))
        process = self.python(
            "import time,sys\nfrom unittest.mock import Mock\nfrom redis import Redis\n"
            "from hybrid_fds.shadow_queue import ShadowQueue\nfrom hybrid_fds.shadow_worker import V2Results, process_one\n"
            f"r=Redis(port={server.port},decode_responses=True)\n"
            "process_one(ShadowQueue(r),V2Results(r),Mock(evaluate=lambda *a: time.sleep(60)),time_limit=1)")
        _, error = process.communicate(timeout=20)
        self.assertNotEqual(process.returncode, 0)
        self.assertIn("Timeout", error)
        self.assertNotIn("demo-A", error)
        self.assertEqual(server.client.hget("ai:jobs:fds:job:" + JOB, "status"), "SUCCEEDED")

    def test_shadow_outage_does_not_reach_fds_and_worker_recovers(self):
        fds, shadow = self.server(), self.server()
        worker = self.worker(shadow, fds)
        queue, jobs = ShadowQueue(shadow.client), JobQueue(fds.client, "fds")
        queue.submit("first", json.dumps(shadow_payload("first")))
        wait_for(lambda: shadow.client.get(queue.result_prefix + "first"))
        shadow.stop()
        with self.assertRaises(RedisError):
            queue.submit(JOB, "{}")
        self.assertEqual(fds.client.eval(FDS_SUBMIT, 2, jobs.job_prefix + JOB, jobs.keys[0], JOB, "{}"), 1)
        self.assertTrue(process_fds(jobs, lambda payload: v2_result()))
        done = fds.client.hgetall(jobs.job_prefix + JOB)
        self.assertEqual((done["status"], json.loads(done["result"])), ("SUCCEEDED", v2_result()))
        self.assertIsNone(worker.poll())
        shadow.start()
        self.assertEqual(queue.submit(JOB, json.dumps(shadow_payload())), ACCEPTED)
        raw = wait_for(lambda: shadow.client.get(queue.result_prefix + JOB))
        self.assertEqual(json.loads(raw)["state"], "COMPLETED")
        self.assertEqual(fds.client.hgetall(jobs.job_prefix + JOB), done)

    def test_saturated_shadow_queue_on_a_shared_server_leaves_fds_working(self):
        server = self.server()
        queue, jobs = ShadowQueue(server.client), JobQueue(server.client, "fds")
        body = "x" * 1_000_000
        answers = [queue.submit(f"job-{i}", body) for i in range(80)]
        self.assertEqual((answers.count(ACCEPTED), answers.count(FULL)), (50, 30))
        self.assertLess(server.client.info("memory")["used_memory"], 80_000_000)
        self.assertEqual(server.client.eval(FDS_SUBMIT, 2, jobs.job_prefix + JOB, jobs.keys[0], JOB, "{}"), 1)
        self.assertTrue(process_fds(jobs, lambda payload: v2_result()))
        self.assertEqual(server.client.hget(jobs.job_prefix + JOB, "status"), "SUCCEEDED")
