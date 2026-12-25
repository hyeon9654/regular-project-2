package external.transfer.fds;

import com.zaxxer.hikari.HikariDataSource;
import io.lettuce.core.ClientOptions;
import io.lettuce.core.KeyScanCursor;
import io.lettuce.core.KeyValue;
import io.lettuce.core.LettuceFutures;
import io.lettuce.core.RedisClient;
import io.lettuce.core.RedisCommandTimeoutException;
import io.lettuce.core.RedisFuture;
import io.lettuce.core.RedisURI;
import io.lettuce.core.ScanArgs;
import io.lettuce.core.ScanCursor;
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
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Queue;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Waits for the V2 result of each transfer and sends only the detected ones (LOW, HIGH) to the customer log
 * check (ai-server/hybrid_fds). It does not depend on the customer app asking again.
 * The check only records. Nothing here may delay, fail or change a transfer.
 */
@Slf4j
@Component
@ConditionalOnExpression("'${fink.fds.shadow.enabled:${FDS_SHADOW_ENABLED:false}}'.trim().equalsIgnoreCase('true')")
public class ShadowJobs implements DisposableBean {
    static final String PREFIX = "fds:shadow:v1:";
    static final String FDS_JOB = "ai:jobs:fds:job:";
    private static final Duration REDIS_TIMEOUT = Duration.ofSeconds(1);
    private static final int MAX_PAYLOAD_BYTES = 1_048_576;
    // On a shared Redis the last part of the memory belongs to the FDS queue.
    private static final double MEMORY_LIMIT = 0.7;
    private static final long LOG_INTERVAL_NANOS = TimeUnit.MINUTES.toNanos(1);
    // V2 itself gives up after three leases of 30 seconds. A longer wait only covers a backlog.
    private static final long WAIT_NANOS = TimeUnit.MINUTES.toNanos(10);
    private static final long TURN_NANOS = TimeUnit.SECONDS.toNanos(2);
    private static final int READS_PER_TURN = 100;
    // A restart looks back over the jobs that V2 finished within this time.
    static final int RECOVERY_SECONDS = 600;
    private static final int FDS_RETENTION_SECONDS = 86_400;
    private static final int SCAN_COUNT = 200;
    private static final int SCANS_PER_TURN = 5;
    private static final int MAX_SCANS = 1_000;
    private static final Pattern JOB_ID = Pattern.compile("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}");
    // Longer than one attempt can take: two queries of 2 seconds and a few Redis calls of 1 second.
    private static final int RESERVE_SECONDS = 60;
    private static final int SEEN_SECONDS = 86_400;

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

    // One transfer is checked once, also when its FDS job ID changes or several servers see it.
    static final String RESERVE = """
            local owner = redis.call('GET', KEYS[1])
            if owner == 'done' then return 0 end
            if owner and owner ~= ARGV[1] then return -1 end
            redis.call('SET', KEYS[1], ARGV[1], 'EX', ARGV[2])
            return 1
            """;
    static final String RELEASE = """
            if redis.call('GET', KEYS[1]) == ARGV[1] then return redis.call('DEL', KEYS[1]) end
            return 0
            """;
    // The reservation is checked again in the same step that registers the job, in case it ran out meanwhile.
    static final String REGISTER = "if redis.call('GET', KEYS[6]) ~= ARGV[6] then return -3 end\n"
            + "local function submit()\n" + SUBMIT + "end\n" + """
            local result = submit()
            if result == -1 then
                redis.call('DEL', KEYS[6])
            else
                redis.call('SET', KEYS[6], 'done', 'EX', ARGV[7])
            end
            return result
            """;

    /** One FDS job. A recovered one starts with its ID only. */
    private static final class Check {
        private final String jobId;
        private final long until = System.nanoTime() + WAIT_NANOS;
        private String requestNo;
        private Long accountId;
        private FdsPredictionResult.RiskLevel level;
        private int attempts;
        private long nextTry;

        private Check(String jobId, String requestNo, Long accountId) {
            this.jobId = jobId;
            this.requestNo = requestNo;
            this.accountId = accountId;
        }
    }

    private record Outcome(boolean retry, String reason) {
        private static final Outcome FINISHED = new Outcome(false, null);
        private static final Outcome FULL = new Outcome(true, "REDIS_QUEUE_FULL");
    }

    private final HikariDataSource database;
    private final ShadowHistory history;
    private final JsonMapper json;
    private final int maxWaiting;
    private final int jobSeconds;
    private final int maxWatched;
    private final long[] retryNanos;
    private final ClientResources resources;
    private final RedisClient client;
    private final RedisURI fdsUri;
    private final RedisURI shadowUri;
    private final ScheduledExecutorService executor;
    private final String instance = UUID.randomUUID().toString();
    private final Map<String, long[]> skipped = new ConcurrentHashMap<>();
    // Filled by the request threads. Everything below it belongs to the shadow thread.
    private final Queue<Check> arrivals = new ConcurrentLinkedQueue<>();
    private final AtomicInteger watching = new AtomicInteger();
    private final Map<String, Check> waiting = new LinkedHashMap<>();
    private final List<Check> detected = new ArrayList<>();
    private StatefulRedisConnection<String, String> fds;
    private StatefulRedisConnection<String, String> shadow;
    private ScanCursor recovery = ScanCursor.INITIAL;
    private int scans;
    private int recovered;
    private long readAgain = System.nanoTime();
    private long accepted;

    public ShadowJobs(DataSourceProperties properties, JsonMapper json,
                      @Value("${fink.fds.shadow.redis.url:${FDS_SHADOW_REDIS_URL:}}") String dedicatedUrl,
                      @Value("${ai.jobs.redis.url:}") String sharedUrl,
                      @Value("${fink.fds.shadow.max-waiting:50}") int maxWaiting,
                      @Value("${fink.fds.shadow.job-ttl-seconds:600}") int jobSeconds,
                      @Value("${fink.fds.shadow.poll-ms:500}") int pollMs,
                      @Value("${fink.fds.shadow.retry-seconds:5,30,120}") int[] retrySeconds,
                      @Value("${fink.fds.shadow.max-watched:10000}") int maxWatched) {
        this.json = json;
        this.maxWaiting = Math.max(1, Math.min(50, maxWaiting));
        this.jobSeconds = Math.max(60, Math.min(600, jobSeconds));
        this.maxWatched = Math.max(1, Math.min(10_000, maxWatched));
        // Never more than three repeats, whatever the setting says.
        retryNanos = Arrays.stream(retrySeconds).limit(3)
                .mapToLong(s -> TimeUnit.SECONDS.toNanos(Math.max(1, Math.min(120, s)))).toArray();
        boolean dedicated = !dedicatedUrl.isBlank();
        // The V2 result is always on the FDS Redis. Only the check may use its own.
        fdsUri = endpoint(sharedUrl);
        shadowUri = dedicated ? endpoint(dedicatedUrl) : fdsUri;
        if (fdsUri == null || shadowUri == null) {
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
        client = RedisClient.create(resources);
        client.setOptions(ClientOptions.builder()
                .disconnectedBehavior(ClientOptions.DisconnectedBehavior.REJECT_COMMANDS)
                .socketOptions(SocketOptions.builder().connectTimeout(REDIS_TIMEOUT).build()).build());
        // One thread and a fixed delay: a slow turn moves the next one back and never runs beside it.
        executor = Executors.newSingleThreadScheduledExecutor(task -> {
            Thread thread = new Thread(task, "fds-shadow");
            thread.setDaemon(true);
            return thread;
        });
        int delay = Math.max(100, Math.min(5_000, pollMs));
        executor.scheduleWithFixedDelay(this::turn, delay, delay, TimeUnit.MILLISECONDS);
        log.info("FDS shadow registration is on ({} Redis)", dedicated ? "dedicated" : "shared FDS");
    }

    /** Called when a new FDS job is registered. Returns at once, never throws and sends nothing by itself. */
    public void offer(String jobId, String requestNo, long accountId) {
        if (executor == null || executor.isShutdown()) return;
        if (watching.incrementAndGet() > maxWatched) {
            watching.decrementAndGet();
            skip("WATCH_FULL");
            return;
        }
        arrivals.add(new Check(jobId, requestNo, accountId));
    }

    // An exception would end the schedule, so each step keeps its own.
    private void turn() {
        for (Check check; (check = arrivals.poll()) != null; ) {
            // Recovery can have found the same job first.
            if (waiting.put(check.jobId, check) != null) watching.decrementAndGet();
        }
        if (System.nanoTime() - readAgain >= 0) {
            try {
                recover();
                readResults();
            } catch (Exception error) {
                skip("FDS_READ_" + error.getClass().getSimpleName());
                readAgain = System.nanoTime() + TURN_NANOS;
            }
        }
        expire();
        try {
            register();
        } catch (Exception error) {
            skip(error.getClass().getSimpleName());
        }
    }

    // The FDS jobs themselves are the record of what was open before a restart. Read in small steps, never KEYS.
    private void recover() {
        if (recovery == null) return;
        for (int i = 0; i < SCANS_PER_TURN; i++) {
            var redis = fds().sync();
            KeyScanCursor<String> page = redis.scan(recovery,
                    ScanArgs.Builder.matches(FDS_JOB + "*").limit(SCAN_COUNT));
            List<String> keys = page.getKeys().stream()
                    .filter(key -> JOB_ID.matcher(key.substring(FDS_JOB.length())).matches()).toList();
            List<Long> lifetimes = await(keys.stream().map(key -> fds().async().ttl(key)).toList());
            for (int k = 0; k < keys.size(); k++) {
                long left = lifetimes.get(k);
                String id = keys.get(k).substring(FDS_JOB.length());
                // No lifetime means V2 has not finished it. Otherwise the lifetime tells when V2 did.
                boolean open = left == -1 || left > FDS_RETENTION_SECONDS - RECOVERY_SECONDS;
                if (!open || waiting.containsKey(id)) continue;
                if (watching.incrementAndGet() > maxWatched) {
                    watching.decrementAndGet();
                    skip("WATCH_FULL");
                    continue;
                }
                waiting.put(id, new Check(id, null, null));
                recovered++;
            }
            recovery = page;
            if (page.isFinished() || ++scans >= MAX_SCANS) {
                log.info("FDS shadow recovery finished jobs={} complete={}", recovered, page.isFinished());
                recovery = null;
                return;
            }
        }
    }

    private void readResults() {
        List<Check> batch = waiting.values().stream().limit(READS_PER_TURN).toList();
        if (batch.isEmpty()) return;
        List<List<KeyValue<String, String>>> rows = await(batch.stream()
                .map(check -> fds().async().hmget(FDS_JOB + check.jobId, "status", "result")).toList());
        for (int i = 0; i < batch.size(); i++) {
            Check check = batch.get(i);
            waiting.remove(check.jobId);
            String status = rows.get(i).get(0).getValueOrElse(null);
            if ("QUEUED".equals(status) || "RUNNING".equals(status)) {
                waiting.put(check.jobId, check); // to the end, so every job gets its turn
                continue;
            }
            String reason = status == null ? "V2_MISSING" : "FAILED".equals(status) ? "V2_FAILED" : null;
            if (reason == null) reason = read(check, rows.get(i).get(1).getValueOrElse(null));
            if (check.level != null && check.level != FdsPredictionResult.RiskLevel.NORMAL) {
                detected.add(check);
                check.nextTry = System.nanoTime();
            } else {
                // A normal transfer ends here: no customer query and no Redis write.
                watching.decrementAndGet();
                if (reason != null) skip(reason);
            }
        }
    }

    private String read(Check check, String raw) {
        try {
            FdsPredictionResult result = FdsPredictionResult.fromJson(json.readTree(raw));
            if (check.requestNo == null) check.requestNo = result.requestNo();
            if (!check.requestNo.equals(result.requestNo())) return "V2_INVALID";
            check.level = result.riskLevel();
            return null;
        } catch (RuntimeException error) {
            return "V2_INVALID";
        }
    }

    private void expire() {
        long now = System.nanoTime();
        for (Iterator<Check> all = waiting.values().iterator(); all.hasNext(); ) {
            if (now - all.next().until < 0) continue;
            all.remove();
            watching.decrementAndGet();
            skip("V2_TIMEOUT");
        }
    }

    private void register() {
        long started = System.nanoTime();
        for (Iterator<Check> all = detected.iterator(); all.hasNext(); ) {
            Check check = all.next();
            long now = System.nanoTime();
            if (now - started > TURN_NANOS || Thread.currentThread().isInterrupted()) return;
            if (now - check.until >= 0) {
                all.remove();
                watching.decrementAndGet();
                skip("GAVE_UP");
                continue;
            }
            if (now - check.nextTry < 0) continue;
            Outcome outcome;
            boolean outage = false;
            try {
                outcome = attempt(check);
            } catch (Exception error) {
                // Messages can contain SQL values or addresses. Keep the type only.
                outcome = new Outcome(true, error.getClass().getSimpleName());
                outage = true;
            }
            if (outcome.reason() != null) skip(outcome.reason());
            if (outcome == Outcome.FULL) {
                // The worker is only behind. This uses up no attempt, and only the time limit ends it.
                check.attempts--;
                return;
            }
            if (outcome.retry() && check.attempts <= retryNanos.length) {
                check.nextTry = System.nanoTime() + retryNanos[check.attempts - 1];
            } else {
                all.remove();
                watching.decrementAndGet();
                if (outcome.retry()) skip("GAVE_UP");
            }
            // The next check would meet the same outage. It keeps its own attempts for later.
            if (outage) return;
        }
    }

    private Outcome attempt(Check check) {
        check.attempts++;
        RedisCommands<String, String> redis = shadow().sync();
        // Without a running worker the job would only expire, so do not even read the history.
        if (redis.exists(PREFIX + "worker") == 0) return new Outcome(true, "NO_WORKER");
        if (memoryIsLow(redis.info("memory"))) return new Outcome(true, "REDIS_MEMORY");
        if (redis.llen(PREFIX + "ready") + redis.zcard(PREFIX + "leases") >= maxWaiting) return Outcome.FULL;
        if (check.accountId == null) {
            check.accountId = history.ownAccount(check.jobId, check.requestNo);
            if (check.accountId == null) return new Outcome(false, "NOT_THIS_DATABASE");
        }
        String seen = seenKey(check.accountId, check.requestNo);
        String token = instance + ":" + check.jobId;
        Long reserved = redis.eval(RESERVE, ScriptOutputType.INTEGER, new String[]{seen}, token,
                String.valueOf(RESERVE_SECONDS));
        if (reserved == 0) return new Outcome(false, "DUPLICATE");
        if (reserved < 0) return new Outcome(true, "IN_PROGRESS_ELSEWHERE");
        long started = System.nanoTime();
        ShadowHistory.Job job;
        String payload;
        try {
            job = history.load(check.jobId, check.requestNo, check.accountId);
            payload = json.writeValueAsString(job.payload());
        } catch (RuntimeException error) {
            // If this fails too, the reservation ends by itself.
            redis.eval(RELEASE, ScriptOutputType.INTEGER, new String[]{seen}, token);
            throw error;
        }
        long loaded = System.nanoTime();
        // When only the reply is lost, the repeat finds the finished mark and registers nothing.
        Long result = redis.eval(REGISTER, ScriptOutputType.INTEGER,
                new String[]{PREFIX + "job:" + check.jobId, PREFIX + "result:" + check.jobId, PREFIX + "ready",
                        PREFIX + "leases", PREFIX + "stats", seen},
                check.jobId, payload, String.valueOf(maxWaiting), String.valueOf(MAX_PAYLOAD_BYTES),
                String.valueOf(jobSeconds), token, String.valueOf(SEEN_SECONDS));
        return switch (result.intValue()) {
            case 1 -> {
                log.info("FDS shadow queued total={} v2Level={} attempt={} history={} complete={} historyMs={} submitMs={}",
                        ++accepted, check.level, check.attempts, job.events(), job.complete(),
                        TimeUnit.NANOSECONDS.toMillis(loaded - started),
                        TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - loaded));
                yield Outcome.FINISHED;
            }
            case 0 -> new Outcome(false, "DUPLICATE");
            case -1 -> Outcome.FULL;
            case -3 -> new Outcome(true, "RESERVATION_LOST");
            default -> new Outcome(false, "OVERSIZE");
        };
    }

    static String seenKey(long accountId, String requestNo) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest((accountId + ":" + requestNo).getBytes(StandardCharsets.UTF_8));
            return PREFIX + "seen:" + HexFormat.of().formatHex(digest, 0, 16);
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException(error);
        }
    }

    private static <T> List<T> await(List<RedisFuture<T>> futures) {
        if (futures.isEmpty()) return List.of();
        if (!LettuceFutures.awaitAll(REDIS_TIMEOUT, futures.toArray(new RedisFuture[0]))) {
            throw new RedisCommandTimeoutException("FDS read");
        }
        return futures.stream().map(future -> future.toCompletableFuture().join()).toList();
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

    // Only the shadow thread opens connections. destroy() closes them after that thread has ended.
    private StatefulRedisConnection<String, String> fds() {
        return fds = open(fds, fdsUri);
    }

    private StatefulRedisConnection<String, String> shadow() {
        return fdsUri.equals(shadowUri) ? fds() : (shadow = open(shadow, shadowUri));
    }

    private StatefulRedisConnection<String, String> open(StatefulRedisConnection<String, String> current, RedisURI uri) {
        if (current != null && current.isOpen()) return current;
        if (current != null) current.closeAsync();
        return client.connect(uri);
    }

    @Override
    public void destroy() throws InterruptedException {
        if (executor == null) return;
        executor.shutdownNow();
        executor.awaitTermination(2L * ShadowHistory.QUERY_SECONDS + 1, TimeUnit.SECONDS);
        Stream.of(fds, shadow).filter(Objects::nonNull).forEach(StatefulRedisConnection::closeAsync);
        client.shutdown(0, 1, TimeUnit.SECONDS);
        resources.shutdown(0, 1, TimeUnit.SECONDS);
        database.close();
    }
}
