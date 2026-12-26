"""Separate shadow process, started by start.py. Off by default.

By hand, from ai-server: python -m hybrid_fds.shadow_worker
"""
import faulthandler
import logging
import os
import signal
import sys
import threading
from pathlib import Path
from uuid import uuid4

from dotenv import load_dotenv
from redis.exceptions import RedisError

from job_worker import JobQueue, redis_connection

from .runtime import ShadowRuntime, record
from .shadow_queue import PRESENCE_SECONDS, RESULT_SECONDS, ShadowQueue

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


def connections():
    """The dedicated Redis when its URL is set, otherwise the existing AI job Redis with separate keys."""
    fds_url = os.getenv("AI_JOBS_REDIS_URL", "").strip()
    shadow_url = os.getenv("FDS_SHADOW_REDIS_URL", "").strip()
    if not fds_url:
        raise ValueError("AI_JOBS_REDIS_URL is empty")
    keep = int(os.getenv("FDS_SHADOW_RESULT_SECONDS") or RESULT_SECONDS)
    if not 60 <= keep <= RESULT_SECONDS:
        raise ValueError(f"FDS_SHADOW_RESULT_SECONDS must be between 60 and {RESULT_SECONDS}")
    queue = ShadowQueue(redis_connection(shadow_url or fds_url), result_seconds=keep)
    return queue, V2Results(redis_connection(fds_url)), bool(shadow_url)


def announce(queue, token, active, stop):
    """Keep the worker key alive. A second worker waits here and takes over when the first one is gone."""
    reported = None
    while not stop.is_set():
        try:
            state = "ACTIVE" if queue.present(token) else "STANDBY"
        except RedisError:
            state = "UNREACHABLE"
        active.set() if state == "ACTIVE" else active.clear()
        if state != reported:
            reported = state
            LOG.log(logging.INFO if state == "ACTIVE" else logging.WARNING, "FDS shadow worker state=%s", state)
        stop.wait(1 if state == "STANDBY" else PRESENCE_SECONDS / 3)


def poll(queue, results, runtime, stop, active=None):
    while not stop.is_set():
        if active is not None and not active.is_set():
            stop.wait(0.5)
            continue
        try:
            if not process_one(queue, results, runtime):
                stop.wait(0.5)
        except Exception as error:
            # Includes Redis outages. An unfinished job comes back through its lease.
            LOG.warning("Shadow step failed (%s)", type(error).__name__)
            stop.wait(2)


def stop_with_parent(stop):
    # start.py holds the other end. It closes on a normal stop and when start.py is killed.
    os.read(sys.stdin.fileno(), 1)
    stop.set()


def main(arguments=()):
    load_dotenv(Path(__file__).resolve().parents[1] / ".env")
    logging.basicConfig(level=logging.INFO)
    if not enabled():
        LOG.info("FDS shadow is disabled")
        return 0
    try:
        queue, results, dedicated = connections()
    except ValueError as error:
        LOG.error("FDS shadow stays off: %s", error)
        return 2
    stop, active, token = threading.Event(), threading.Event(), uuid4().hex
    for name in ("SIGINT", "SIGTERM", "SIGBREAK"):
        if hasattr(signal, name):
            signal.signal(getattr(signal, name), lambda *_: stop.set())
    if "--stop-on-stdin-close" in arguments:
        threading.Thread(target=stop_with_parent, args=(stop,), daemon=True).start()
    runtime = ShadowRuntime()  # load the rules before the producer sees a worker
    presence = threading.Thread(target=announce, args=(queue, token, active, stop), daemon=True)
    presence.start()
    LOG.info("FDS shadow worker started (%s Redis)", "dedicated" if dedicated else "shared FDS")
    poll(queue, results, runtime, stop, active)
    presence.join(5)
    try:
        queue.leave(token)
    except RedisError:
        pass  # the key ends by itself
    LOG.info("FDS shadow worker stopped")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
