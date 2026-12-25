"""Separate shadow process: python -m hybrid_fds.shadow_worker (from ai-server). Off by default."""
import faulthandler
import logging
import os
import sys
import threading
from pathlib import Path
from uuid import uuid4

from dotenv import load_dotenv
from redis.exceptions import RedisError

from job_worker import JobQueue, redis_connection

from .runtime import ShadowRuntime, record
from .shadow_queue import ShadowQueue

LOG = logging.getLogger(__name__)
TIME_LIMIT_SECONDS = 10  # below the 30 second lease
DEFER_MS = 2_000
MAX_DEFERS = 60


def enabled():
    return os.getenv("FDS_SHADOW_ENABLED", "false").strip().lower() == "true"


class V2Results:
    """Read-only view of the FDS job. Never writes, claims or extends it."""

    def __init__(self, redis):
        self.redis = redis
        self.prefix = JobQueue(redis, "fds").job_prefix

    def read(self, job_id):
        try:
            status, result = self.redis.hmget(self.prefix + job_id, "status", "result")
        except RedisError:
            return "UNREACHABLE", None
        return status or "NOT_FOUND", result


def process_one(queue, results, runtime, time_limit=TIME_LIMIT_SECONDS):
    token = uuid4().hex
    job = queue.claim(token)
    if job is None:
        return False
    job_id, payload, defers = job
    status, result = results.read(job_id)
    if status in ("QUEUED", "RUNNING", "UNREACHABLE") and defers < MAX_DEFERS:
        queue.defer(job_id, token, DEFER_MS)
        return True
    if status != "SUCCEEDED":
        outcome = record("V2_UNAVAILABLE", status)
    else:
        # A stuck check ends this process only. The lease then returns the job once.
        faulthandler.dump_traceback_later(time_limit, exit=True, file=sys.__stderr__)
        try:
            outcome = runtime.evaluate(job_id, payload, result)
        finally:
            faulthandler.cancel_dump_traceback_later()
    stored = queue.complete(job_id, token, outcome)
    # No job, request, member or account identifiers in the log.
    LOG.log(logging.INFO if outcome["state"] == "COMPLETED" else logging.WARNING,
            "FDS shadow state=%s reason=%s data=%s finding=%s stored=%s", outcome["state"],
            outcome["reason"], outcome.get("data"), outcome.get("customerFinding"), bool(stored))
    return True


def poll(queue, results, runtime, stop):
    while not stop.is_set():
        try:
            if not process_one(queue, results, runtime):
                stop.wait(0.5)
        except Exception as error:
            # Includes Redis outages. An unfinished job comes back through its lease.
            LOG.warning("Shadow step failed (%s)", type(error).__name__)
            stop.wait(2)


def main():
    load_dotenv(Path(__file__).resolve().parents[1] / ".env")
    logging.basicConfig(level=logging.INFO)
    if not enabled():
        LOG.info("FDS shadow is disabled")
        return
    # Two explicit settings, so sharing the FDS Redis is a decision and not a default.
    queue = ShadowQueue(redis_connection(os.environ["FDS_SHADOW_REDIS_URL"]))
    results = V2Results(redis_connection(os.environ["AI_JOBS_REDIS_URL"]))
    LOG.info("FDS shadow worker started")
    try:
        poll(queue, results, ShadowRuntime(), threading.Event())
    except KeyboardInterrupt:
        LOG.info("FDS shadow worker stopped")


if __name__ == "__main__":
    main()
