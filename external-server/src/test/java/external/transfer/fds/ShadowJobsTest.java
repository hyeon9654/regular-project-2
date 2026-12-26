package external.transfer.fds;

import external.transfer.dto.TransferCreateRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.boot.jdbc.autoconfigure.DataSourceProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.net.ServerSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;

/** Behaviour without a Redis server. The service test in ai-server/hybrid_fds covers the connected path. */
class ShadowJobsTest {
    private final DataSourceProperties source = properties();
    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withUserConfiguration(ShadowJobs.class)
            .withBean(DataSourceProperties.class, () -> source)
            .withBean(JsonMapper.class, () -> JsonMapper.builder().build());

    private static DataSourceProperties properties() {
        DataSourceProperties value = new DataSourceProperties();
        value.setUrl("jdbc:postgresql://127.0.0.1:1/unused");
        value.setDriverClassName("org.postgresql.Driver");
        return spy(value);
    }

    @Test
    void isAbsentUnlessSwitchedOn() {
        context.run(app -> assertThat(app).doesNotHaveBean(ShadowJobs.class));
        for (String value : new String[]{"false", "", "1", "yes"}) {
            context.withPropertyValues("fink.fds.shadow.enabled=" + value)
                    .run(app -> assertThat(app).hasNotFailed().doesNotHaveBean(ShadowJobs.class));
        }
    }

    @Test
    void theEnvironmentNameAloneSwitchesItOn() {
        // Existing application.properties files do not contain the new line yet.
        context.withPropertyValues("FDS_SHADOW_ENABLED=true", "ai.jobs.redis.url=redis://127.0.0.1:1")
                .run(app -> assertThat(app).hasSingleBean(ShadowJobs.class));
        context.withPropertyValues("fink.fds.shadow.enabled=TRUE", "ai.jobs.redis.url=redis://127.0.0.1:1")
                .run(app -> assertThat(app).hasSingleBean(ShadowJobs.class));
    }

    @Test
    void aWrongAddressSwitchesOnlyTheShadowOff() {
        for (String url : new String[]{"", "redis://example.com:6379", "http://localhost", "redis://localhost?x=1", "::"}) {
            context.withPropertyValues("fink.fds.shadow.enabled=true", "ai.jobs.redis.url=" + url).run(app -> {
                assertThat(app).hasNotFailed();
                app.getBean(ShadowJobs.class).offer("job", "RQ", 1);
            });
        }
        verify(source, never()).initializeDataSourceBuilder();
    }

    @Test
    @Timeout(20)
    void anUnreachableOrSilentRedisNeverBlocksTheCaller() throws Exception {
        try (ServerSocket silent = new ServerSocket(0, 1)) {
            for (int port : new int[]{1, silent.getLocalPort()}) {
                context.withPropertyValues("fink.fds.shadow.enabled=true",
                        "ai.jobs.redis.url=redis://127.0.0.1:" + port).run(app -> {
                    ShadowJobs shadow = app.getBean(ShadowJobs.class);
                    long started = System.nanoTime();
                    for (int i = 0; i < 500; i++) shadow.offer("job-" + i, "RQ-" + i, 1);
                    assertThat(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started)).isLessThan(500);
                });
            }
        }
    }

    @Test
    void offersAfterShutdownAreIgnored() {
        ShadowJobs[] kept = new ShadowJobs[1];
        context.withPropertyValues("fink.fds.shadow.enabled=true", "ai.jobs.redis.url=redis://127.0.0.1:1")
                .run(app -> kept[0] = app.getBean(ShadowJobs.class));
        kept[0].offer("job", "RQ", 1);
    }

    @Test
    void theLastPartOfALimitedRedisIsLeftToFds() {
        assertThat(ShadowJobs.memoryIsLow("# Memory\r\nused_memory:900\r\nmaxmemory:0\r\n")).isFalse();
        assertThat(ShadowJobs.memoryIsLow("used_memory:699\r\nmaxmemory:1000\r\n")).isFalse();
        assertThat(ShadowJobs.memoryIsLow("used_memory:700\r\nmaxmemory:1000\r\n")).isTrue();
        assertThat(ShadowJobs.memoryIsLow("")).isFalse();
    }

    @Test
    void registrationScriptAndKeysMatchThePythonQueue() throws Exception {
        String python = Files.readString(Path.of("../ai-server/hybrid_fds/shadow_queue.py")).replace("\r\n", "\n");
        assertThat(python).contains("SUBMIT = \"\"\"\n" + ShadowJobs.SUBMIT + "\"\"\"")
                .contains("PREFIX = \"" + ShadowJobs.PREFIX + "\"").contains("prefix + \"worker\"");
    }

    @Test
    void aTransferHasOneMarkWithoutItsNumberInIt() {
        assertThat(ShadowJobs.seenKey(7, "RQ-1")).matches("fds:shadow:v1:seen:[0-9a-f]{32}")
                .isEqualTo(ShadowJobs.seenKey(7, "RQ-1"))
                .isNotEqualTo(ShadowJobs.seenKey(8, "RQ-1")).isNotEqualTo(ShadowJobs.seenKey(7, "RQ-2"));
    }

    @Test
    void theRecoveredJobIdIsComputedAsInFdsClient() throws Exception {
        Class<?> fdsClient = Class.forName("external.transfer.FdsClient");
        for (String amount : new String[]{"10", "12500.00", "1000000", "0.10"}) {
            TransferCreateRequest request = new TransferCreateRequest();
            request.setRequestNo("RQ-1");
            request.setAccountId(7L);
            request.setToAccountNo("110-2000");
            request.setAmount(new BigDecimal(amount));
            String expected = ReflectionTestUtils.invokeMethod(fdsClient, "jobId", 3L, request, 5_900_000L);
            // The database column returns the amount with two decimals.
            assertThat(ShadowHistory.jobId(5_900_000L, 3, 7, "110-2000", new BigDecimal(amount).setScale(2), "RQ-1"))
                    .isEqualTo(expected);
        }
    }
}
