package external.incident.explanation;

import external.ai.AiJobs;
import external.common.exception.BusinessException;
import io.lettuce.core.RedisException;
import io.lettuce.core.ScriptOutputType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
class ExplanationAnalysis {
    private static final String TYPE = "explanation";
    private static final String JOB_PREFIX = "ai:jobs:" + TYPE + ":job:";
    private static final String SCHEDULE = "ai:jobs:" + TYPE + ":schedule";
    private static final String RETENTION_SECONDS = "604800";
    private static final String ENQUEUE = """
            local status = redis.call('HGET', KEYS[2], 'status')
            if status and (ARGV[2] ~= 'retry' or status ~= 'FAILED') then return 0 end
            local now = tonumber(redis.call('TIME')[1])
            redis.call('PERSIST', KEYS[2])
            redis.call('HDEL', KEYS[2], 'token', 'result', 'finishedAt')
            redis.call('HSET', KEYS[2], 'status', 'QUEUED')
            redis.call('ZADD', KEYS[1], now, ARGV[1])
            return 1
            """;
    private static final String CLAIM = """
            local now = tonumber(redis.call('TIME')[1])
            local due = redis.call('ZRANGEBYSCORE', KEYS[1], '-inf', now, 'LIMIT', 0, 1)
            if #due == 0 then return nil end
            local id = due[1]
            local job = ARGV[1] .. id
            local status = redis.call('HGET', job, 'status')
            if status == 'QUEUED' then
                redis.call('HSET', job, 'status', 'RUNNING', 'token', ARGV[2])
                redis.call('ZADD', KEYS[1], now + 300, id)
                return id
            end
            if status == 'RUNNING' then
                redis.call('HDEL', job, 'token')
                redis.call('HSET', job, 'status', 'FAILED', 'finishedAt', now)
                redis.call('EXPIRE', job, ARGV[3])
            end
            redis.call('ZREM', KEYS[1], id)
            return nil
            """;
    private static final String FINISH = """
            local now = tonumber(redis.call('TIME')[1])
            local deadline = redis.call('ZSCORE', KEYS[1], ARGV[1])
            if not deadline or tonumber(deadline) <= now
                or redis.call('HGET', KEYS[2], 'token') ~= ARGV[2] then return 0 end
            redis.call('HSET', KEYS[2], 'status', ARGV[3], 'finishedAt', now)
            if ARGV[3] == 'SUCCEEDED' then redis.call('HSET', KEYS[2], 'result', ARGV[4]) end
            redis.call('HDEL', KEYS[2], 'token')
            redis.call('ZREM', KEYS[1], ARGV[1])
            redis.call('EXPIRE', KEYS[2], ARGV[5])
            return 1
            """;

    private final JdbcTemplate db;
    private final ExplanationAi ai;
    private final JsonMapper json;
    private final AiJobs jobs;
    private final ThreadPoolTaskScheduler explanationScheduler;
    private long recoveryCursor;

    record Summary(long explanationId, String status, Instant finishedAt, JsonNode result) {}

    void enqueueAfterCommit(long explanationId) {
        if (!jobs.enabled()) return;
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                try {
                    explanationScheduler.execute(() -> {
                        try {
                            enqueue(explanationId, "initial");
                        } catch (RedisException error) {
                            log.warn("Explanation analysis enqueue will be recovered for submission {}", explanationId);
                        }
                    });
                } catch (TaskRejectedException error) {
                    log.warn("Explanation analysis enqueue will be recovered for submission {}", explanationId);
                }
            }
        });
    }

    void retry(long explanationId) {
        if (!jobs.enabled()) throw new BusinessException(ReviewWorkflow.WorkflowError.AI_UNAVAILABLE);
        try {
            if (!enqueue(explanationId, "retry")) throw new BusinessException(ReviewWorkflow.WorkflowError.STALE_REVIEW);
        } catch (RedisException error) {
            throw new BusinessException(ReviewWorkflow.WorkflowError.AI_UNAVAILABLE);
        }
    }

    private boolean enqueue(long explanationId, String mode) {
        String id = Long.toString(explanationId);
        return jobs.<Long>evaluate(ENQUEUE, ScriptOutputType.INTEGER, keys(id), id, mode) == 1L;
    }

    Summary latest(Long explanationId) {
        if (explanationId == null || !jobs.enabled()) return null;
        try {
            var fields = jobs.read(TYPE, explanationId.toString());
            String status = fields.get("status");
            if (status == null) return null;
            String finishedAt = fields.get("finishedAt");
            String result = fields.get("result");
            return new Summary(explanationId, status,
                    finishedAt == null ? null : Instant.ofEpochSecond(Long.parseLong(finishedAt)),
                    result == null ? null : json.readTree(result));
        } catch (RedisException error) {
            return new Summary(explanationId, "UNAVAILABLE", null, null);
        }
    }

    boolean active(Long explanationId) {
        var status = latest(explanationId);
        return status != null && ("QUEUED".equals(status.status) || "RUNNING".equals(status.status)
                || "UNAVAILABLE".equals(status.status));
    }

    @Bean
    static ThreadPoolTaskScheduler explanationScheduler() {
        var scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(3);
        scheduler.setThreadNamePrefix("explanation-");
        return scheduler;
    }

    @Scheduled(fixedDelay = 5000, scheduler = "explanationScheduler")
    public void recoverMissingJobs() {
        if (!jobs.enabled()) return;
        try {
            var recent = db.queryForList("""
                    SELECT x.explanation_id FROM public.explanation x
                    WHERE x.explanation_id > ?
                      AND x.created_at >= (CURRENT_TIMESTAMP AT TIME ZONE 'Asia/Seoul') - INTERVAL '24 hours'
                      AND x.explanation_id=(SELECT max(latest.explanation_id) FROM public.explanation latest
                                            WHERE latest.case_id=x.case_id)
                      AND (SELECT stage FROM public.progress WHERE case_id=x.case_id
                           ORDER BY created_at DESC, event_id DESC LIMIT 1)='소명도착'
                    ORDER BY x.explanation_id LIMIT 64
                    """, Long.class, recoveryCursor);
            for (long id : recent) enqueue(id, "initial");
            recoveryCursor = recent.size() == 64 ? recent.get(recent.size() - 1) : 0;
        } catch (RedisException error) {
            log.debug("Explanation analysis recovery could not reach Redis");
        }
    }

    @Scheduled(fixedDelay = 1000, scheduler = "explanationScheduler")
    public void processNext() {
        if (!jobs.enabled()) return;
        try {
            String token = UUID.randomUUID().toString();
            String id = jobs.evaluate(CLAIM, ScriptOutputType.VALUE, new String[]{SCHEDULE},
                    JOB_PREFIX, token, RETENTION_SECONDS);
            if (id == null) return;
            String result = "";
            try {
                long explanationId = Long.parseLong(id);
                if (isCurrentSubmission(explanationId)) {
                    result = json.writeValueAsString(ai.analyze(explanationId));
                }
            } catch (RuntimeException error) {
                log.warn("Explanation analysis for submission {} failed ({})", id, error.getClass().getSimpleName());
            }
            jobs.evaluate(FINISH, ScriptOutputType.INTEGER, keys(id), id, token,
                    result.isEmpty() ? "FAILED" : "SUCCEEDED", result, RETENTION_SECONDS);
        } catch (RedisException error) {
            log.debug("Explanation analysis worker could not reach Redis");
        }
    }

    private boolean isCurrentSubmission(long id) {
        return Boolean.TRUE.equals(db.queryForObject("""
                SELECT EXISTS (
                    SELECT 1 FROM public.explanation x WHERE x.explanation_id=?
                      AND x.explanation_id=(SELECT max(latest.explanation_id) FROM public.explanation latest
                                            WHERE latest.case_id=x.case_id)
                      AND (SELECT stage FROM public.progress WHERE case_id=x.case_id
                           ORDER BY created_at DESC, event_id DESC LIMIT 1) IN ('소명도착','검토중','반려')
                )
                """, Boolean.class, id));
    }

    private static String[] keys(String id) {
        return new String[]{SCHEDULE, JOB_PREFIX + id};
    }
}
