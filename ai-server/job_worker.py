import json
import logging
import os
from pathlib import Path
import threading
from urllib.parse import urlsplit
from uuid import uuid4

from dotenv import load_dotenv
from redis import Redis
from redis.exceptions import RedisError

LOG = logging.getLogger(__name__)
HEALTH_KEY = "ai:worker:heartbeat"
LEASE_MS = 30_000
MAX_ATTEMPTS = 3
FDS_RETENTION_SECONDS = 86_400

# Each state transition is atomic. Redis time keeps lease decisions consistent across workers.
CLAIM = """
local time = redis.call('TIME')
local now = time[1] * 1000 + math.floor(time[2] / 1000)
local expired = redis.call('ZRANGEBYSCORE', KEYS[2], '-inf', now, 'LIMIT', 0, 20)
for _, id in ipairs(expired) do
    local job = ARGV[1] .. id
    if redis.call('HGET', job, 'status') == 'RUNNING' then
        if tonumber(redis.call('HGET', job, 'attempts')) >= tonumber(ARGV[4]) then
            redis.call('HSET', job, 'status', 'FAILED')
            if tonumber(ARGV[5]) > 0 then
                redis.call('HSET', job, 'payload_fingerprint', redis.sha1hex(redis.call('HGET', job, 'payload')))
                redis.call('HDEL', job, 'payload')
                redis.call('EXPIRE', job, ARGV[5])
            end
        else
            redis.call('HSET', job, 'status', 'QUEUED')
            redis.call('LPUSH', KEYS[1], id)
        end
        redis.call('HDEL', job, 'token')
    end
    redis.call('ZREM', KEYS[2], id)
end
local id = redis.call('RPOP', KEYS[1])
if not id then return nil end
local job = ARGV[1] .. id
if redis.call('HGET', job, 'status') ~= 'QUEUED' then return nil end
local attempt = redis.call('HINCRBY', job, 'attempts', 1)
redis.call('HSET', job, 'status', 'RUNNING', 'token', ARGV[2])
redis.call('ZADD', KEYS[2], now + tonumber(ARGV[3]), id)
return {id, redis.call('HGET', job, 'payload'), attempt}
"""

UPDATE = """
if redis.call('HGET', KEYS[3], 'token') ~= ARGV[2] then return 0 end
local time = redis.call('TIME')
local now = time[1] * 1000 + math.floor(time[2] / 1000)
local deadline = redis.call('ZSCORE', KEYS[2], ARGV[1])
if not deadline or tonumber(deadline) <= now then return 0 end
local action = ARGV[3]
if action == 'RENEW' then
    redis.call('ZADD', KEYS[2], now + tonumber(ARGV[4]), ARGV[1])
    return 1
end
redis.call('ZREM', KEYS[2], ARGV[1])
redis.call('HDEL', KEYS[3], 'token')
redis.call('HSET', KEYS[3], 'status', action)
if action == 'QUEUED' then
    redis.call('LPUSH', KEYS[1], ARGV[1])
else
    if action == 'SUCCEEDED' then redis.call('HSET', KEYS[3], 'result', ARGV[5]) end
    if tonumber(ARGV[6]) > 0 then
        redis.call('HSET', KEYS[3], 'payload_fingerprint', redis.sha1hex(redis.call('HGET', KEYS[3], 'payload')))
        redis.call('HDEL', KEYS[3], 'payload')
        redis.call('EXPIRE', KEYS[3], ARGV[6])
    end
end
return 1
"""


class JobQueue:
    def __init__(self, redis, kind, lease_ms=LEASE_MS):
        self.redis = redis
        prefix = f"ai:jobs:{kind}:"
        self.keys = [prefix + "ready", prefix + "leases"]
        self.job_prefix = prefix + "job:"
        self.lease_ms = lease_ms
        self.retention = FDS_RETENTION_SECONDS if kind == "fds" else 0

    def claim(self, token):
        return self.redis.eval(CLAIM, 2, *self.keys, self.job_prefix, token,
                               self.lease_ms, MAX_ATTEMPTS, self.retention)

    def update(self, job_id, token, action, result=""):
        return self.redis.eval(UPDATE, 3, *self.keys, self.job_prefix + job_id,
                               job_id, token, action, self.lease_ms, result, self.retention)


def process_one(queue, handler):
    token = uuid4().hex
    job = queue.claim(token)
    if job is None:
        return False
    job_id, payload, attempt = job
    done = threading.Event()

    def renew():
        while not done.wait(queue.lease_ms / 3000):
            try:
                if not queue.update(job_id, token, "RENEW"):
                    return
            except RedisError:
                LOG.warning("Could not renew %s job lease", queue.job_prefix)

    heartbeat = threading.Thread(target=renew, daemon=True)
    heartbeat.start()
    try:
        result = json.dumps(handler(json.loads(payload)), allow_nan=False)
        queue.update(job_id, token, "SUCCEEDED", result)
    except RedisError:
        raise
    except Exception as error:
        LOG.warning("%s attempt %s failed (%s)", queue.job_prefix, attempt, type(error).__name__)
        queue.update(job_id, token, "FAILED" if attempt >= MAX_ATTEMPTS else "QUEUED")
    finally:
        done.set()
        heartbeat.join()
    return True


def poll(queue, handler):
    wait = threading.Event().wait
    while True:
        try:
            if not process_one(queue, handler):
                wait(0.25)
        except RedisError:
            LOG.warning("Redis operation failed for %s", queue.job_prefix)
            wait(1)


def predict(payload):
    from fds.schemas import PredictionRequest
    from fds.service import predict_transfer

    return predict_transfer(PredictionRequest.model_validate(payload)).model_dump()


# Market jobs are handled by market/controller.py (issues, feedback, assistant); these only hand the payload over.
def collect(payload):
    from market import controller as market_controller

    return market_controller.issues(payload)


def feedback(payload):
    from market import controller as market_controller

    return market_controller.feedback(payload)


def assistant(payload):
    from market import controller as market_controller

    # A staff member is waiting, so the controller answers once and returns an empty text on failure (Spring sends 502).
    return market_controller.assistant(payload)


def redis_connection(url):
    endpoint = urlsplit(url)
    if endpoint.hostname is None or endpoint.query or endpoint.fragment or (
        endpoint.scheme != "rediss"
        and (endpoint.scheme != "redis" or endpoint.hostname not in {"localhost", "127.0.0.1", "::1"})
    ):
        raise ValueError("AI job Redis requires TLS or a loopback connection")
    options = {}
    if endpoint.scheme == "rediss":
        options.update(ssl_check_hostname=True, ssl_cert_reqs="required")
    return Redis.from_url(url, decode_responses=True, socket_timeout=3, **options)


def poll_explanations(redis):
    from explanation.worker import process_one

    wait = threading.Event().wait
    while True:
        try:
            if not process_one(redis):
                wait(1)
        except RedisError:
            LOG.warning("Redis operation failed for explanation jobs")
            wait(1)


def publish_heartbeat(redis):
    wait = threading.Event().wait
    while True:
        try:
            redis.set(HEALTH_KEY, "ok", ex=15)
        except RedisError:
            LOG.warning("Could not publish AI worker heartbeat")
        wait(5)


if __name__ == "__main__":
    load_dotenv(Path(__file__).with_name(".env"))
    logging.basicConfig(level=logging.INFO)
    redis = redis_connection(os.environ["AI_JOBS_REDIS_URL"])
    for _ in range(2):
        threading.Thread(target=poll, args=(JobQueue(redis, "fds"), predict), daemon=True).start()
    threading.Thread(target=poll, args=(JobQueue(redis, "market-feedback"), feedback), daemon=True).start()
    for _ in range(2):
        threading.Thread(target=poll, args=(JobQueue(redis, "market-assistant"), assistant), daemon=True).start()
    threading.Thread(target=poll_explanations, args=(redis,), daemon=True).start()
    threading.Thread(target=publish_heartbeat, args=(redis,), daemon=True).start()
    # Market work stays serial to respect the Gemini quota. It runs alongside FDS.
    poll(JobQueue(redis, "market"), collect)
