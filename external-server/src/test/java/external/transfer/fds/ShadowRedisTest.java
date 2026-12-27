package external.transfer.fds;

import com.zaxxer.hikari.HikariDataSource;
import io.lettuce.core.RedisClient;
import io.lettuce.core.ScriptOutputType;
import io.lettuce.core.api.StatefulRedisConnection;
import io.lettuce.core.api.sync.RedisCommands;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.jdbc.autoconfigure.DataSourceProperties;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.function.BooleanSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/** The registration scripts and the result reader on a disposable local Redis. It clears that Redis. */
@EnabledIfEnvironmentVariable(named = "FDS_SHADOW_TEST_REDIS_URL", matches = "redis://127\\.0\\.0\\.1:.*")
@Timeout(40)
class ShadowRedisTest {
    private static final String URL = System.getenv("FDS_SHADOW_TEST_REDIS_URL");
    private static final String P = ShadowJobs.PREFIX;
    private RedisClient client;
    private StatefulRedisConnection<String, String> connection;
    private RedisCommands<String, String> redis;
    private final String seen = ShadowJobs.seenKey(7, "RQ-1");

    @BeforeEach
    void connect() {
        client = RedisClient.create(URL);
        connection = client.connect();
        redis = connection.sync();
        assertThat(redis.keys("*")).as("only an empty test Redis").allMatch(key -> key.startsWith("fds:") || key.startsWith("ai:"));
        redis.flushdb();
    }

    @AfterEach
    void close() {
        redis.flushdb();
        connection.close();
        client.shutdown();
    }

    private long reserve(String token, int seconds) {
        return redis.<Long>eval(ShadowJobs.RESERVE, ScriptOutputType.INTEGER, new String[]{seen}, token, "" + seconds);
    }

    private long register(String id, String token, int places, String payload) {
        return redis.<Long>eval(ShadowJobs.REGISTER, ScriptOutputType.INTEGER, new String[]{P + "job:" + id,
                        P + "result:" + id, P + "ready", P + "leases", P + "stats", seen},
                id, payload, "" + places, "100", "600", token, "86400");
    }

    @Test
    void oneOwnerAtATimeAndOnlyOneRegistration() {
        assertThat(reserve("a", 60)).isEqualTo(1);
        assertThat(reserve("a", 60)).as("its own repeat").isEqualTo(1);
        assertThat(reserve("b", 60)).as("another server").isEqualTo(-1);
        assertThat(register("job-b", "b", 50, "{}")).as("no registration without the reservation").isEqualTo(-3);
        assertThat(register("job-a", "a", 50, "{}")).isEqualTo(1);
        assertThat(redis.get(seen)).isEqualTo("done");
        assertThat(redis.ttl(seen)).isBetween(86_000L, 86_400L);
        // The reply of the registration was lost: the repeat must not add a second job, nor under another job ID.
        assertThat(reserve("a", 60)).isZero();
        assertThat(register("job-other-window", "a", 50, "{}")).isEqualTo(-3);
        assertThat(redis.lrange(P + "ready", 0, -1)).containsExactly("job-a");
    }

    @Test
    void aReservationThatRanOutPassesToTheNextOwner() throws Exception {
        assertThat(reserve("a", 1)).isEqualTo(1);
        waitUntil(() -> redis.exists(seen) == 0);
        assertThat(reserve("b", 60)).isEqualTo(1);
        assertThat(register("job-a", "a", 50, "{}")).as("the slow first owner").isEqualTo(-3);
        assertThat(redis.<Long>eval(ShadowJobs.RELEASE, ScriptOutputType.INTEGER, new String[]{seen}, "a"))
                .as("the slow first owner must not free the second one").isZero();
        assertThat(register("job-b", "b", 50, "{}")).isEqualTo(1);
        assertThat(redis.lrange(P + "ready", 0, -1)).containsExactly("job-b");
    }

    @Test
    void aFullQueueFreesTheTransferAndAnOversizeOneEndsIt() {
        redis.lpush(P + "ready", "other");
        reserve("a", 60);
        assertThat(register("job-a", "a", 1, "{}")).isEqualTo(-1);
        assertThat(redis.exists(seen)).isZero();
        assertThat(reserve("a", 60)).isEqualTo(1);
        assertThat(register("job-a", "a", 50, "x".repeat(101))).isEqualTo(-2);
        assertThat(reserve("a", 60)).isZero();
        assertThat(redis.lrange(P + "ready", 0, -1)).containsExactly("other");
    }

    @Test
    void manyServersAtOnceRegisterOneJob() throws Exception {
        var pool = Executors.newFixedThreadPool(8);
        try {
            List<Callable<Long>> all = IntStream.range(0, 200).<Callable<Long>>mapToObj(i -> () ->
                    reserve("server-" + i, 60) == 1 ? register("job-" + i, "server-" + i, 50, "{}") : 0).toList();
            long registered = 0;
            for (var done : pool.invokeAll(all)) registered += done.get() == 1 ? 1 : 0;
            assertThat(registered).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
        assertThat(redis.llen(P + "ready")).isEqualTo(1);
    }

    private ShadowJobs shadow(int maxWatched) {
        DataSourceProperties source = new DataSourceProperties();
        source.setUrl("jdbc:postgresql://127.0.0.1:1/unused");
        source.setDriverClassName("org.postgresql.Driver");
        return new ShadowJobs(source, JsonMapper.builder().build(), "", URL, 50, 600, 100, new int[]{1, 1, 1, 1, 1}, maxWatched);
    }

    private String v2(String number, String status, double score, boolean suspicious, String level) {
        String id = UUID.randomUUID().toString();
        redis.hset(ShadowJobs.FDS_JOB + id, "status", status);
        if (level != null) redis.hset(ShadowJobs.FDS_JOB + id, "result", """
                {"requestNo":"%s","status":"evaluated","riskScore":%s,"isSuspicious":%s,"riskLevel":"%s"}"""
                .formatted(number, score, suspicious, level));
        return id;
    }

    private static int watched(ShadowJobs shadow) {
        return ((Number) ReflectionTestUtils.getField(shadow, "watching")).intValue();
    }

    private static HikariDataSource database(ShadowJobs shadow) {
        return (HikariDataSource) ReflectionTestUtils.getField(shadow, "database");
    }

    private long calls(String command) {
        Matcher found = Pattern.compile("cmdstat_" + command + ":calls=(\\d+)").matcher(redis.info("commandstats"));
        return found.find() ? Long.parseLong(found.group(1)) : 0;
    }

    @Test
    void onlyDetectedTransfersReachTheDatabaseAndTheRepeatsEnd() throws Exception {
        redis.set(P + "worker", "test");
        ShadowJobs shadow = shadow(100);
        try {
            waitUntil(() -> ReflectionTestUtils.getField(shadow, "recovery") == null);
            long evals = calls("eval");
            shadow.offer(v2("N", "SUCCEEDED", 0.1, false, "NORMAL"), "N", 7);
            shadow.offer(v2("F", "FAILED", 0, false, null), "F", 7);
            shadow.offer(v2("someone-else", "SUCCEEDED", 0.9, true, "HIGH"), "X", 7);
            shadow.offer(v2("S", "SUCCEEDED", 0.1, true, "NORMAL"), "S", 7);
            shadow.offer(UUID.randomUUID().toString(), "GONE", 7);
            waitUntil(() -> watched(shadow) == 0);
            assertThat(database(shadow).getHikariPoolMXBean()).as("no database pool was needed").isNull();
            assertThat(calls("eval")).as("no Redis write").isEqualTo(evals);
            assertThat(redis.keys(P + "*")).containsExactly(P + "worker");

            // Detected: it tries the history, which fails here, frees the transfer each time and gives up.
            for (String level : List.of("LOW", "HIGH")) {
                shadow.offer(v2(level, "SUCCEEDED", level.equals("LOW") ? 0.75 : 0.9, true, level), level, 7);
            }
            waitUntil(() -> watched(shadow) == 0);
            assertThat(calls("eval") - evals).as("2 transfers, 4 attempts, reserve and release").isEqualTo(16);
            assertThat(redis.keys(P + "*")).containsExactly(P + "worker");

            // Nothing to watch: no Redis command at all.
            long before = calls("hmget") + calls("scan") + calls("exists");
            Thread.sleep(500);
            assertThat(calls("hmget") + calls("scan") + calls("exists")).isEqualTo(before);
        } finally {
            shadow.destroy();
        }
        assertThat(database(shadow).isClosed()).isTrue();
    }

    @Test
    void aFullQueueIsWaitedForWithoutReadingTheHistory() throws Exception {
        redis.set(P + "worker", "test");
        for (int i = 0; i < 50; i++) redis.lpush(P + "ready", "other-" + i);
        ShadowJobs shadow = shadow(100);
        try {
            shadow.offer(v2("LOW", "SUCCEEDED", 0.75, true, "LOW"), "LOW", 7);
            long evals = calls("eval");
            Thread.sleep(6_000);  // longer than all repeats together
            assertThat(watched(shadow)).isEqualTo(1);
            assertThat(calls("eval")).isEqualTo(evals);
            assertThat(database(shadow).getHikariPoolMXBean()).isNull();
            redis.del(P + "ready");
            waitUntil(() -> watched(shadow) == 0);  // the history fails here, so it is tried and given up
            assertThat(calls("eval") - evals).isEqualTo(8);
        } finally {
            shadow.destroy();
        }
    }

    @Test
    void waitingJobsAreLimitedAndAReturnedSlotIsUsedAgain() throws Exception {
        ShadowJobs shadow = shadow(3);
        try {
            waitUntil(() -> ReflectionTestUtils.getField(shadow, "recovery") == null);
            List<String> open = IntStream.range(0, 5).mapToObj(i -> v2("W" + i, "QUEUED", 0, false, null)).toList();
            for (int i = 0; i < 5; i++) shadow.offer(open.get(i), "W" + i, 7);
            assertThat(watched(shadow)).isEqualTo(3);
            open.forEach(id -> redis.hset(ShadowJobs.FDS_JOB + id, "status", "FAILED"));
            waitUntil(() -> watched(shadow) == 0);
            shadow.offer(open.get(0), "W0", 7);
            assertThat(watched(shadow)).isEqualTo(1);
        } finally {
            shadow.destroy();
        }
    }

    @Test
    void shutdownLeavesNoThreadAndNoConnection() throws Exception {
        long connections = redis.clientList().lines().count();
        for (int i = 0; i < 5; i++) {
            ShadowJobs shadow = shadow(100);
            shadow.offer(v2("T", "QUEUED", 0, false, null), "T", 7);
            waitUntil(() -> redis.clientList().lines().count() > connections);
            assertThat(threads("fds-shadow")).isEqualTo(1);
            shadow.destroy();
        }
        waitUntil(() -> threads("fds-shadow") == 0 && redis.clientList().lines().count() == connections);
    }

    private static long threads(String name) {
        return Thread.getAllStackTraces().keySet().stream().filter(t -> t.isAlive() && t.getName().equals(name)).count();
    }

    private static void waitUntil(BooleanSupplier ready) throws InterruptedException {
        long end = System.nanoTime() + 20_000_000_000L;
        while (!ready.getAsBoolean()) {
            assertThat(System.nanoTime()).as("still waiting").isLessThan(end);
            Thread.sleep(50);
        }
    }
}
