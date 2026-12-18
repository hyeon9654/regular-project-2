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

@Slf4j
@Service
@RequiredArgsConstructor
class ExplanationAnalysis {
    private static final String TYPE = "explanation";
    private static final String JOB_PREFIX = "ai:jobs:" + TYPE + ":job:";
    private static final String SCHEDULE = "ai:jobs:" + TYPE + ":schedule";
    private static final String QUEUE_RETENTION_SECONDS = "604800";
    private static final String ENQUEUE = """
            local status = redis.call('HGET', KEYS[2], 'status')
            local backfill = status == 'QUEUED' and redis.call('HEXISTS', KEYS[2], 'payload') == 0
            if status and not backfill and (ARGV[2] ~= 'retry' or status ~= 'FAILED') then return 0 end
            local now = tonumber(redis.call('TIME')[1])
            redis.call('HDEL', KEYS[2], 'token', 'result', 'finishedAt', 'missingSince')
            redis.call('HSET', KEYS[2], 'status', 'QUEUED', 'payload', ARGV[3])
            redis.call('EXPIRE', KEYS[2], ARGV[4])
            redis.call('ZADD', KEYS[1], now, ARGV[1])
            return 1
            """;
    private final JdbcTemplate db;
    private final ExplanationJobInput input;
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
                        } catch (RuntimeException error) {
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
        var current = jobs.read(TYPE, id);
        String status = current.get("status");
        boolean missingPayload = "QUEUED".equals(status) && !current.containsKey("payload");
        if (status != null && !missingPayload && !("retry".equals(mode) && "FAILED".equals(status))) return false;
        String payload = json.writeValueAsString(input.load(explanationId));
        return jobs.<Long>evaluate(ENQUEUE, ScriptOutputType.INTEGER,
                keys(id), id, mode, payload, QUEUE_RETENTION_SECONDS) == 1L;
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

    private static String[] keys(String id) {
        return new String[]{SCHEDULE, JOB_PREFIX + id};
    }
}
