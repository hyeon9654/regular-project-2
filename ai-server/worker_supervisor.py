"""Start the Redis workers together with start.py and stop them with it.

Each worker stays a separate process, so a crash or a stuck check cannot take the HTTP server down.
Only `python start.py` uses this. Reload or multi-worker uvicorn commands import start:app and start nothing.
"""
import logging
import os
import signal
import subprocess
import sys
import threading
import time
from collections import deque
from contextlib import contextmanager
from pathlib import Path

from redis.exceptions import RedisError

LOG = logging.getLogger("workers")
HERE = Path(__file__).resolve().parent
RESTART_DELAYS = (2, 4, 8, 16, 30)  # seconds. One more failure within the window ends it
RESTART_WINDOW_SECONDS = 600
FINAL_EXIT_CODES = (0, 2)  # switched off, or a setting that a restart cannot fix
# job_worker.py writes a 15 second heartbeat every 5 seconds. Less than this left means it has stopped.
HEARTBEAT_ALIVE_MS = 8_000


def switched_on(name, default):
    return os.getenv(name, default).strip().lower() == "true"


class Worker:
    def __init__(self, name, arguments, stop, ready=None, stop_by_stdin=False, grace=12):
        self.name, self.arguments, self.stop = name, arguments, stop
        self.ready, self.stop_by_stdin, self.grace = ready, stop_by_stdin, grace
        self.process = None
        self.thread = threading.Thread(target=self.run, name=f"worker-{name}", daemon=True)

    def run(self):
        failures = deque()
        while not self.stop.is_set():
            if self.ready and not self.ready(self.stop):
                return
            try:
                code = self.run_once()
            except OSError as error:
                LOG.error("%s could not be started (%s)", self.name, type(error).__name__)
                code = 1
            if self.stop.is_set():
                return
            if code in FINAL_EXIT_CODES:
                LOG.info("%s ended with code %s and is not restarted", self.name, code)
                return
            now = time.monotonic()
            failures.append(now)
            while failures[0] < now - RESTART_WINDOW_SECONDS:
                failures.popleft()
            if len(failures) > len(RESTART_DELAYS):
                LOG.error("%s failed %s times within %s seconds and stays off. Restart start.py after fixing it",
                          self.name, len(failures), RESTART_WINDOW_SECONDS)
                return
            delay = RESTART_DELAYS[len(failures) - 1]
            LOG.warning("%s ended with code %s, restart %s of %s in %s seconds",
                        self.name, code, len(failures), len(RESTART_DELAYS), delay)
            self.stop.wait(delay)

    def run_once(self):
        # Ctrl+C must reach start.py only. It then stops the workers in order.
        options = ({"creationflags": subprocess.CREATE_NEW_PROCESS_GROUP} if os.name == "nt"
                   else {"start_new_session": True})
        self.process = subprocess.Popen(
            [sys.executable, *self.arguments], cwd=HERE,
            stdin=subprocess.PIPE if self.stop_by_stdin else subprocess.DEVNULL, **options)
        LOG.info("%s started (pid %s)", self.name, self.process.pid)
        try:
            while self.process.poll() is None and not self.stop.wait(0.5):
                pass
        finally:
            self.close()
        return self.process.returncode

    def close(self):
        process = self.process
        if process.stdin:
            process.stdin.close()  # the worker finishes its current job and leaves
            try:
                process.wait(self.grace)
            except subprocess.TimeoutExpired:
                LOG.warning("%s did not stop in time", self.name)
        if process.poll() is None:
            process.terminate()  # an unfinished job returns to its queue when the lease ends
            try:
                process.wait(5)
            except subprocess.TimeoutExpired:
                process.kill()
                process.wait()


def no_other_job_worker(url):
    """Wait while another job_worker.py serves the queues, and take over when it stops."""
    from job_worker import HEALTH_KEY, redis_connection

    redis = redis_connection(url)

    def ready(stop):
        reported = None
        while not stop.is_set():
            try:
                state = "BUSY" if redis.pttl(HEALTH_KEY) > HEARTBEAT_ALIVE_MS else "FREE"
            except RedisError:
                state = "UNREACHABLE"
            if state == "FREE":
                return True
            if state != reported:
                reported = state
                LOG.warning("AI job Redis is unreachable. The HTTP server keeps running and the worker waits"
                            if state == "UNREACHABLE" else
                            "Another job_worker.py is active or has just stopped. Waiting instead of starting a second one")
            stop.wait(2)
        return False

    return ready


def planned_workers(stop):
    if not switched_on("AI_WORKERS_AUTOSTART", "true"):
        LOG.info("Worker autostart is off")
        return []
    url = os.getenv("AI_JOBS_REDIS_URL", "").strip()
    if not url:
        LOG.warning("AI_JOBS_REDIS_URL is empty. Only the HTTP server runs")
        return []
    workers = []
    try:
        workers.append(Worker("job_worker", ["job_worker.py"], stop, ready=no_other_job_worker(url)))
    except ValueError as error:
        LOG.error("Workers stay off: %s", error)
        return []
    if switched_on("FDS_SHADOW_ENABLED", "false"):
        workers.append(Worker("shadow_worker", ["-m", "hybrid_fds.shadow_worker", "--stop-on-stdin-close"],
                              stop, stop_by_stdin=True))
    else:
        LOG.info("FDS shadow is off")
    return workers


@contextmanager
def running_workers():
    if not LOG.handlers:
        handler = logging.StreamHandler()
        handler.setFormatter(logging.Formatter("%(levelname)s:     [%(name)s] %(message)s"))
        LOG.addHandler(handler)
        LOG.setLevel(logging.INFO)
        LOG.propagate = False

    def leave(*_):
        raise SystemExit(0)

    # uvicorn repeats the signal after its own shutdown. Without a handler the workers would be left behind.
    for name in ("SIGTERM", "SIGHUP", "SIGBREAK"):
        if hasattr(signal, name):
            signal.signal(getattr(signal, name), leave)
    stop = threading.Event()
    workers = planned_workers(stop)
    for worker in workers:
        worker.thread.start()
    try:
        yield workers
    finally:
        stop.set()
        for worker in workers:
            worker.thread.join(worker.grace + 8)
        if workers:
            LOG.info("Workers stopped")
