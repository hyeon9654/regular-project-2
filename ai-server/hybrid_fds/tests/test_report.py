"""The status command reads only and shows no address or customer value."""
import contextlib
import io
import os
from unittest.mock import patch

from redis.exceptions import ConnectionError as RedisDown

from hybrid_fds import report
from hybrid_fds.tests.support import JOB
from hybrid_fds.tests.test_worker import QueueCase


class ReportTest(QueueCase):
    def run_report(self, *arguments):
        out = io.StringIO()
        with (patch.object(report, "connections", return_value=(self.queue, self.results, False)),
              patch.object(report, "load_dotenv"), contextlib.redirect_stdout(out),
              patch.object(self.redis, "info", return_value={"used_memory": 2**20, "maxmemory": 0})):
            code = report.main(arguments)
        return code, out.getvalue()

    def test_result_is_found_by_request_number(self):
        self.finish_v2()
        self.submit()
        self.run_one()
        before = {k: self.redis.type(k) for k in self.redis.keys()}
        code, text = self.run_report("--request", "demo-A", "--recent", "5")
        self.assertEqual(code, 0)
        self.assertEqual(text.count(JOB), 2)
        self.assertIn("신호 없음", text)
        self.assertEqual({k: self.redis.type(k) for k in self.redis.keys()}, before)
        self.assertEqual(self.run_report("--request", "other")[0], 3)

    def test_missing_worker_is_visible(self):
        self.assertIn("신호 없음 (Spring이", self.run_report()[1])
        self.queue.present("a")
        self.assertIn("Shadow Worker: 실행 중", self.run_report()[1])

    def test_outage_hides_the_address(self):
        with patch.object(self.redis, "ping", side_effect=RedisDown("redis://:secret@host")):
            code, text = self.run_report()
        self.assertEqual(code, 1)
        self.assertNotIn("secret", text)

    def test_wrong_setting(self):
        out = io.StringIO()
        with (patch.dict(os.environ, {"AI_JOBS_REDIS_URL": ""}), patch.object(report, "load_dotenv"),
              contextlib.redirect_stdout(out)):
            self.assertEqual(report.main([]), 2)
