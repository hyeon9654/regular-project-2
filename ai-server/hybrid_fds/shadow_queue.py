"""Bounded Redis queue for shadow jobs. Shares no key with ai:jobs:*."""
import json

PREFIX = "fds:shadow:v1:"
MAX_WAITING = 50
MAX_PAYLOAD_BYTES = 1_048_576
PAYLOAD_SECONDS = 600
RESULT_SECONDS = 86_400
LEASE_MS = 30_000
MAX_ATTEMPTS = 2
PRESENCE_SECONDS = 15

ACCEPTED, DUPLICATE, FULL, OVERSIZE = 1, 0, -1, -2

# The producer never waits. A full queue drops the shadow job and leaves the FDS job alone.
SUBMIT = """
local function count(name) redis.call('HINCRBY', KEYS[5], name, 1) end
if redis.call('EXISTS', KEYS[1]) == 1 or redis.call('EXISTS', KEYS[2]) == 1 then
    count('duplicate')
    return 0
end
if string.len(ARGV[2]) > tonumber(ARGV[4]) then
    count('oversize')
    return -2
end
if redis.call('LLEN', KEYS[3]) + redis.call('ZCARD', KEYS[4]) >= tonumber(ARGV[3]) then
    count('full')
    return -1
end
redis.call('HSET', KEYS[1], 'payload', ARGV[2], 'attempts', 0, 'defers', 0)
redis.call('EXPIRE', KEYS[1], ARGV[5])
redis.call('LPUSH', KEYS[3], ARGV[1])
redis.call('EXPIRE', KEYS[3], ARGV[5])
count('accepted')
return 1
"""

# A lease without a token is a deferred job. Both return to the queue when the time is over.
CLAIM = """
local function count(name) redis.call('HINCRBY', KEYS[3], name, 1) end
local time = redis.call('TIME')
local now = time[1] * 1000 + math.floor(time[2] / 1000)
for _, id in ipairs(redis.call('ZRANGEBYSCORE', KEYS[2], '-inf', now, 'LIMIT', 0, 20)) do
    local job = ARGV[1] .. id
    redis.call('ZREM', KEYS[2], id)
    if redis.call('EXISTS', job) == 0 then
        count('expired')
    elseif tonumber(redis.call('HGET', job, 'attempts')) >= tonumber(ARGV[5]) then
        redis.call('SET', ARGV[2] .. id, ARGV[7], 'EX', ARGV[6], 'NX')
        redis.call('DEL', job)
        count('ABANDONED')
    else
        redis.call('HDEL', job, 'token')
        redis.call('RPUSH', KEYS[1], id)
        redis.call('EXPIRE', KEYS[1], ARGV[8])
    end
end
for _ = 1, 100 do
    local id = redis.call('RPOP', KEYS[1])
    if not id then return nil end
    local job = ARGV[1] .. id
    if redis.call('EXISTS', job) == 0 then
        count('expired')
    elseif redis.call('HEXISTS', job, 'token') == 0 then
        redis.call('HSET', job, 'token', ARGV[3])
        redis.call('HINCRBY', job, 'attempts', 1)
        if redis.call('PTTL', job) < 2 * tonumber(ARGV[4]) then
            redis.call('PEXPIRE', job, 2 * tonumber(ARGV[4]))
        end
        redis.call('ZADD', KEYS[2], now + tonumber(ARGV[4]), id)
        return {id, redis.call('HGET', job, 'payload'), tonumber(redis.call('HGET', job, 'defers'))}
    end
end
return nil
"""

# The token fences a worker that lost its lease, so one job stores at most one result.
FINISH = """
if redis.call('HGET', KEYS[1], 'token') ~= ARGV[2] then return 0 end
if ARGV[3] == 'DEFER' then
    local time = redis.call('TIME')
    local now = time[1] * 1000 + math.floor(time[2] / 1000)
    redis.call('HDEL', KEYS[1], 'token')
    redis.call('HINCRBY', KEYS[1], 'attempts', -1)
    redis.call('HINCRBY', KEYS[1], 'defers', 1)
    redis.call('ZADD', KEYS[3], now + tonumber(ARGV[5]), ARGV[1])
    return 1
end
redis.call('ZREM', KEYS[3], ARGV[1])
redis.call('DEL', KEYS[1])
if not redis.call('SET', KEYS[2], ARGV[4], 'EX', ARGV[5], 'NX') then return 0 end
redis.call('HINCRBY', KEYS[4], ARGV[3], 1)
return 1
"""

# One active worker per Redis. The producer registers nothing while this key is missing.
PRESENT = """
local owner = redis.call('GET', KEYS[1])
if owner and owner ~= ARGV[1] then return 0 end
redis.call('SET', KEYS[1], ARGV[1], 'EX', ARGV[2])
return 1
"""

LEAVE = """
if redis.call('GET', KEYS[1]) == ARGV[1] then return redis.call('DEL', KEYS[1]) end
return 0
"""

ABANDONED = json.dumps({"schema": 1, "mode": "shadow", "state": "ABANDONED", "reason": "ATTEMPTS_EXHAUSTED"})


class ShadowQueue:
    def __init__(self, redis, prefix=PREFIX, max_waiting=MAX_WAITING, lease_ms=LEASE_MS,
                 result_seconds=RESULT_SECONDS):
        self.redis = redis
        self.job_prefix = prefix + "job:"
        self.result_prefix = prefix + "result:"
        self.ready, self.leases, self.stats = prefix + "ready", prefix + "leases", prefix + "stats"
        self.worker = prefix + "worker"
        self.result_seconds = result_seconds
        self.max_waiting = max_waiting
        self.lease_ms = lease_ms

    def submit(self, job_id, payload):
        """Reference producer. ShadowJobs.java uses the same script."""
        return self.redis.eval(SUBMIT, 5, self.job_prefix + job_id, self.result_prefix + job_id,
                               self.ready, self.leases, self.stats, job_id, payload,
                               self.max_waiting, MAX_PAYLOAD_BYTES, PAYLOAD_SECONDS)

    def claim(self, token):
        return self.redis.eval(CLAIM, 3, self.ready, self.leases, self.stats, self.job_prefix,
                               self.result_prefix, token, self.lease_ms, MAX_ATTEMPTS,
                               self.result_seconds, ABANDONED, PAYLOAD_SECONDS)

    def _finish(self, job_id, token, action, value, time):
        return self.redis.eval(FINISH, 4, self.job_prefix + job_id, self.result_prefix + job_id,
                               self.leases, self.stats, job_id, token, action, value, time)

    def defer(self, job_id, token, delay_ms):
        return self._finish(job_id, token, "DEFER", "", delay_ms)

    def complete(self, job_id, token, outcome):
        return self._finish(job_id, token, outcome["state"], json.dumps(outcome, allow_nan=False),
                            self.result_seconds)

    def present(self, token):
        return bool(self.redis.eval(PRESENT, 1, self.worker, token, PRESENCE_SECONDS))

    def leave(self, token):
        return self.redis.eval(LEAVE, 1, self.worker, token)
