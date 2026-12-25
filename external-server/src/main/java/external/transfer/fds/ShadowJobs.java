package external.transfer.fds;

import com.zaxxer.hikari.HikariDataSource;
import io.lettuce.core.ClientOptions;
import io.lettuce.core.RedisClient;
import io.lettuce.core.RedisURI;
import io.lettuce.core.ScriptOutputType;
import io.lettuce.core.SocketOptions;
import io.lettuce.core.api.StatefulRedisConnection;
import io.lettuce.core.api.sync.RedisCommands;
import io.lettuce.core.resource.ClientResources;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.boot.jdbc.autoconfigure.DataSourceProperties;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Hands finished FDS registrations to the customer log check (ai-server/hybrid_fds).
 * The check only records. Nothing here may delay, fail or change a transfer.
 */
@Slf4j
@Component
@ConditionalOnExpression("'${fink.fds.shadow.enabled:${FDS_SHADOW_ENABLED:false}}'.trim().equalsIgnoreCase('true')")
public class ShadowJobs implements DisposableBean {
    static final String PREFIX = "fds:shadow:v1:";
    static final int MAX_PENDING = 20;
    private static final Duration REDIS_TIMEOUT = Duration.ofSeconds(1);
    private static final int MAX_PAYLOAD_BYTES = 1_048_576;
    // On a shared Redis the last part of the memory belongs to the FDS queue.
    private static final double MEMORY_LIMIT = 0.7;
    private static final long LOG_INTERVAL_NANOS = TimeUnit.MINUTES.toNanos(1);

    // Same text as SUBMIT in ai-server/hybrid_fds/shadow_queue.py. A contract test compares both.
    static final String SUBMIT = """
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
            """;

    private final HikariDataSource database;
    private final ShadowHistory history;
    private final JsonMapper json;
    private final int maxWaiting;
    private final int jobSeconds;
    private final ClientResources resources;
    private final RedisClient client;
    private final ThreadPoolExecutor executor;
    private final Map<String, long[]> skipped = new ConcurrentHashMap<>();
    private final AtomicLong accepted = new AtomicLong();
    private StatefulRedisConnection<String, String> connection;

    public ShadowJobs(DataSourceProperties properties, JsonMapper json,
                      @Value("${fink.fds.shadow.redis.url:${FDS_SHADOW_REDIS_URL:}}") String dedicatedUrl,
                      @Value("${ai.jobs.redis.url:}") String sharedUrl,
                      @Value("${fink.fds.shadow.max-waiting:50}") int maxWaiting,
                      @Value("${fink.fds.shadow.job-ttl-seconds:600}") int jobSeconds) {
        this.json = json;
        this.maxWaiting = Math.max(1, Math.min(50, maxWaiting));
        this.jobSeconds = Math.max(60, Math.min(600, jobSeconds));
        boolean dedicated = !dedicatedUrl.isBlank();
        RedisURI uri = endpoint(dedicated ? dedicatedUrl : sharedUrl);
        if (uri == null) {
            // A wrong shadow setting must not stop the transfer service.
            log.error("FDS shadow is off: its Redis URL is missing or is neither rediss:// nor a loopback address");
            database = null;
            history = null;
            resources = null;
            client = null;
            executor = null;
            return;
        }
        database = ownConnection(properties);
        history = new ShadowHistory(database);
        resources = ClientResources.builder().ioThreadPoolSize(2).computationThreadPoolSize(2).build();
        client = RedisClient.create(resources, uri);
        client.setOptions(ClientOptions.builder()
                .disconnectedBehavior(ClientOptions.DisconnectedBehavior.REJECT_COMMANDS)
                .socketOptions(SocketOptions.builder().connectTimeout(REDIS_TIMEOUT).build()).build());
        executor = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS, new ArrayBlockingQueue<>(MAX_PENDING), task -> {
            Thread thread = new Thread(task, "fds-shadow");
            thread.setDaemon(true);
            return thread;
        });
        // Create the thread now, so a transfer request never pays for it.
        executor.prestartCoreThread();
        log.info("FDS shadow registration is on ({} Redis)", dedicated ? "dedicated" : "shared FDS");
    }

    /** Returns at once and never throws. A shadow job that cannot be taken is dropped. */
    public void offer(String jobId, String requestNo, long accountId) {
        if (executor == null) return;
        try {
            executor.execute(() -> register(jobId, requestNo, accountId));
        } catch (RejectedExecutionException busy) {
            skip("LOCAL_QUEUE_FULL");
        } catch (RuntimeException error) {
            skip(error.getClass().getSimpleName());
        }
    }

    private void register(String jobId, String requestNo, long accountId) {
        try {
            RedisCommands<String, String> redis = connection().sync();
            // Without a running worker the job would only expire, so do not even read the history.
            if (redis.exists(PREFIX + "worker") == 0) {
                skip("NO_WORKER");
                return;
            }
            if (memoryIsLow(redis.info("memory"))) {
                skip("REDIS_MEMORY");
                return;
            }
            long started = System.nanoTime();
            ShadowHistory.Job job = history.load(jobId, requestNo, accountId);
            long loaded = System.nanoTime();
            String payload = json.writeValueAsString(job.payload());
            Long result = redis.eval(SUBMIT, ScriptOutputType.INTEGER,
                    new String[]{PREFIX + "job:" + jobId, PREFIX + "result:" + jobId, PREFIX + "ready",
                            PREFIX + "leases", PREFIX + "stats"},
                    jobId, payload, String.valueOf(maxWaiting), String.valueOf(MAX_PAYLOAD_BYTES),
                    String.valueOf(jobSeconds));
            switch (result.intValue()) {
                case 1 -> log.info("FDS shadow queued total={} history={} complete={} historyMs={} submitMs={}",
                        accepted.incrementAndGet(), job.events(), job.complete(),
                        TimeUnit.NANOSECONDS.toMillis(loaded - started),
                        TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - loaded));
                case 0 -> skip("DUPLICATE");
                case -1 -> skip("REDIS_QUEUE_FULL");
                default -> skip("OVERSIZE");
            }
        } catch (Exception error) {
            // Messages can contain SQL values or addresses. Keep the type only.
            skip(error.getClass().getSimpleName());
        }
    }

    // One line per reason and minute, so an outage cannot flood the log.
    private void skip(String reason) {
        long now = System.nanoTime();
        long[] seen = skipped.computeIfAbsent(reason, ignored -> new long[]{0, now - LOG_INTERVAL_NANOS});
        long count;
        synchronized (seen) {
            seen[0]++;
            if (now - seen[1] < LOG_INTERVAL_NANOS) return;
            seen[1] = now;
            count = seen[0];
        }
        log.warn("FDS shadow skipped reason={} total={} (transfers are not affected)", reason, count);
    }

    static boolean memoryIsLow(String info) {
        long used = 0;
        long limit = 0;
        for (String line : info.split("\r?\n")) {
            if (line.startsWith("used_memory:")) used = Long.parseLong(line.substring(12).trim());
            if (line.startsWith("maxmemory:")) limit = Long.parseLong(line.substring(10).trim());
        }
        return limit > 0 && used >= limit * MEMORY_LIMIT;
    }

    // One connection of its own to the same DB1. The pool of the transfer requests is never shared.
    private static HikariDataSource ownConnection(DataSourceProperties properties) {
        HikariDataSource source = properties.initializeDataSourceBuilder().type(HikariDataSource.class).build();
        source.setPoolName("fds-shadow");
        source.setMaximumPoolSize(1);
        source.setMinimumIdle(0);
        source.setConnectionTimeout(REDIS_TIMEOUT.toMillis());
        source.setInitializationFailTimeout(-1);
        source.setReadOnly(true);
        return source;
    }

    private static RedisURI endpoint(String url) {
        try {
            URI endpoint = URI.create(url.trim());
            boolean remote = "rediss".equals(endpoint.getScheme());
            boolean local = "redis".equals(endpoint.getScheme())
                    && Set.of("localhost", "127.0.0.1", "[::1]").contains(String.valueOf(endpoint.getHost()));
            if (endpoint.getHost() == null || endpoint.getRawQuery() != null || endpoint.getRawFragment() != null
                    || !(remote || local)) return null;
            RedisURI uri = RedisURI.create(url.trim());
            uri.setTimeout(REDIS_TIMEOUT);
            return uri;
        } catch (IllegalArgumentException error) {
            return null;
        }
    }

    // Only the shadow thread and destroy() use the connection.
    private synchronized StatefulRedisConnection<String, String> connection() {
        if (connection == null || !connection.isOpen()) {
            if (connection != null) connection.closeAsync();
            connection = client.connect();
        }
        return connection;
    }

    @Override
    public void destroy() throws InterruptedException {
        if (executor == null) return;
        executor.shutdownNow();
        executor.awaitTermination(ShadowHistory.QUERY_SECONDS + 1L, TimeUnit.SECONDS);
        client.shutdown(0, 1, TimeUnit.SECONDS);
        resources.shutdown(0, 1, TimeUnit.SECONDS);
        database.close();
    }
}
