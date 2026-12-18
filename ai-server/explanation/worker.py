"""Consume explanation jobs from the shared Redis Sorted Set."""
import json
import logging
from uuid import uuid4

from explanation.schemas import AnalyzeRequest

LOG = logging.getLogger(__name__)
PREFIX = "ai:jobs:explanation:"
SCHEDULE = PREFIX + "schedule"
JOB_PREFIX = PREFIX + "job:"
RETENTION = 604800

CLAIM = """
local now = tonumber(redis.call('TIME')[1])
local due = redis.call('ZRANGEBYSCORE', KEYS[1], '-inf', now, 'LIMIT', 0, 1)
if #due == 0 then return nil end
local id = due[1]
local job = ARGV[1] .. id
local status = redis.call('HGET', job, 'status')
if status == 'QUEUED' then
    local payload = redis.call('HGET', job, 'payload')
    if payload then
        redis.call('HSET', job, 'status', 'RUNNING', 'token', ARGV[2])
        redis.call('ZADD', KEYS[1], now + 300, id)
        return {id, payload}
    end
    -- Give Spring time to backfill submissions queued by the previous version.
    local missing = tonumber(redis.call('HGET', job, 'missingSince') or now)
    if missing + 300 > now then
        redis.call('HSET', job, 'missingSince', missing)
        redis.call('ZADD', KEYS[1], now + 5, id)
        return nil
    end
end
if status == 'RUNNING' or status == 'QUEUED' then
    redis.call('HDEL', job, 'token', 'payload', 'missingSince')
    redis.call('HSET', job, 'status', 'FAILED', 'finishedAt', now)
    redis.call('EXPIRE', job, ARGV[3])
end
redis.call('ZREM', KEYS[1], id)
return nil
"""

FINISH = """
local now = tonumber(redis.call('TIME')[1])
local deadline = redis.call('ZSCORE', KEYS[1], ARGV[1])
if not deadline or tonumber(deadline) <= now
    or redis.call('HGET', KEYS[2], 'token') ~= ARGV[2] then return 0 end
redis.call('HSET', KEYS[2], 'status', ARGV[3], 'finishedAt', now)
if ARGV[3] == 'SUCCEEDED' then redis.call('HSET', KEYS[2], 'result', ARGV[4]) end
redis.call('HDEL', KEYS[2], 'token', 'payload', 'missingSince')
redis.call('ZREM', KEYS[1], ARGV[1])
redis.call('EXPIRE', KEYS[2], ARGV[5])
return 1
"""


def process_one(redis):
    token = uuid4().hex
    claimed = redis.eval(CLAIM, 1, SCHEDULE, JOB_PREFIX, token, RETENTION)
    if claimed is None:
        return False
    job_id, payload = claimed
    try:
        from explanation.controller import analyze

        request = AnalyzeRequest.model_validate_json(payload)
        if str(request.explanationId) != job_id:
            raise ValueError("Explanation job ID mismatch")
        result = json.dumps(analyze(request).model_dump(mode="json"), allow_nan=False)
        status = "SUCCEEDED"
    except Exception as error:
        LOG.warning("Explanation job %s failed (%s)", job_id, type(error).__name__)
        status, result = "FAILED", ""
    redis.eval(FINISH, 2, SCHEDULE, JOB_PREFIX + job_id, job_id, token, status, result, RETENTION)
    return True
