package external.transfer;

import external.ai.AiJobs;
import external.transfer.fds.FdsTransactions;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.ApplicationContext;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.redis.connection.lettuce.LettuceClientConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.json.JsonMapper;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TransferWriteConfigurationTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final AiJobs jobs = mock(AiJobs.class);
    private final FdsClient fds = new FdsClient(jobs, JsonMapper.builder().build(),
            mock(FdsTransactions.class), Optional.empty(), Optional.empty());
    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withUserConfiguration(TransferWriteConfiguration.class)
            .withBean(JdbcTemplate.class, () -> jdbc)
            .withBean(TransferRepository.class, () -> mock(TransferRepository.class))
            .withBean(StringRedisTemplate.class, () -> redis)
            .withBean(AiJobs.class, () -> jobs)
            .withBean(LedgerClient.class, () -> mock(LedgerClient.class))
            .withBean(FdsClient.class, () -> fds);

    @Test
    void missingOrDisabledFlagLeavesExistingReadConfigurationAlone() {
        context.run(this::assertWriteDisabled);
        context.withPropertyValues("fink.transfer.write.enabled=false",
                "fink.transfer.write.prerequisites-verified=true").run(this::assertWriteDisabled);
        assertNoReadinessProbe();
        verify(jobs, never()).enabled();
    }

    @Test
    void enablingWithoutPrerequisiteVerificationFailsBeforeConnecting() {
        context.withPropertyValues("fink.transfer.write.enabled=true").run(app ->
                assertThat(app.getStartupFailure()).hasRootCauseMessage("거래 실행 환경의 사전 확인이 필요합니다"));
        assertNoReadinessProbe();
        verify(jobs, never()).enabled();
    }

    @Test
    void missingFdsConfigurationBlocksWriteStartup() {
        enabled().run(app ->
                assertThat(app.getStartupFailure()).hasRootCauseMessage("FDS 작업 Redis 설정이 필요합니다"));
        assertNoReadinessProbe();
    }

    @Test
    void redisRequiresTlsPeerVerificationAndAuthentication() {
        when(jobs.enabled()).thenReturn(true);
        assertInsecureRedis(LettuceClientConfiguration.defaultConfiguration(), "fixture-only");
        assertInsecureRedis(LettuceClientConfiguration.builder().useSsl().disablePeerVerification().build(),
                "fixture-only");
        assertInsecureRedis(LettuceClientConfiguration.builder().useSsl().startTls().build(), "fixture-only");
        assertInsecureRedis(LettuceClientConfiguration.builder().useSsl().build(), null);
        verify(jdbc, never()).queryForObject(anyString(), eq(Boolean.class));
    }

    @Test
    void unavailableRedisBlocksWriteStartup() {
        when(jobs.enabled()).thenReturn(true);
        setRedisConfig(LettuceClientConfiguration.builder().useSsl().build(), "fixture-only");
        when(redis.execute(any(RedisCallback.class))).thenThrow(new DataAccessResourceFailureException("fixture"));
        enabled().run(app ->
                assertThat(app.getStartupFailure()).hasRootCauseMessage("인증된 원장 Redis에 연결할 수 없습니다"));
        verify(jdbc, never()).queryForObject(anyString(), eq(Boolean.class));
    }

    @Test
    void missingDb1ContractBlocksWriteStartup() {
        setReadyRedis();
        when(jdbc.queryForObject(anyString(), eq(Boolean.class))).thenReturn(false);
        enabled().run(app -> assertThat(app.getStartupFailure())
                .hasRootCauseMessage("DB1 거래 스키마, 고유 키, FDS 보류 제약 또는 앱 권한이 준비되지 않았습니다"));
    }

    @Test
    void db1ReadinessQueryFailureBlocksWriteStartup() {
        setReadyRedis();
        when(jdbc.queryForObject(anyString(), eq(Boolean.class)))
                .thenThrow(new DataAccessResourceFailureException("fixture"));
        enabled().run(app ->
                assertThat(app.getStartupFailure()).hasRootCauseMessage("DB1 거래 스키마와 권한을 확인할 수 없습니다"));
    }

    @Test
    void readyConfigurationUsesTheRegisteredJournalAndActualFdsClient() {
        setReadyRedis();
        when(jdbc.queryForObject(anyString(), eq(Boolean.class))).thenReturn(true);
        enabled().run(app -> {
            assertThat(app).hasSingleBean(TransferJournal.class).hasSingleBean(TransferExecution.class);
            TransferExecution execution = app.getBean(TransferExecution.class);
            assertThat(ReflectionTestUtils.getField(execution, "journal")).isSameAs(app.getBean(TransferJournal.class));
            assertThat(ReflectionTestUtils.getField(execution, "riskCheck")).isSameAs(fds);
        });
    }

    private void assertWriteDisabled(ApplicationContext app) {
        assertThat(app.getBeansOfType(TransferJournal.class)).isEmpty();
        assertThat(app.getBeansOfType(TransferExecution.class)).isEmpty();
        assertThat(app.getBeansOfType(LedgerClient.class)).hasSize(1);
    }

    private ApplicationContextRunner enabled() {
        return context.withPropertyValues("fink.transfer.write.enabled=true",
                "fink.transfer.write.prerequisites-verified=true");
    }

    private void assertNoReadinessProbe() {
        verify(jdbc, never()).queryForObject(anyString(), eq(Boolean.class));
        verify(redis, never()).execute(any(RedisCallback.class));
    }

    private void assertInsecureRedis(LettuceClientConfiguration configuration, String password) {
        setRedisConfig(configuration, password);
        enabled().run(app -> assertThat(app.getStartupFailure())
                .hasRootCauseMessage("원장 Redis에 인증과 서버 검증이 포함된 TLS 설정이 필요합니다"));
    }

    private void setReadyRedis() {
        when(jobs.enabled()).thenReturn(true);
        setRedisConfig(LettuceClientConfiguration.builder().useSsl().build(), "fixture-only");
        when(redis.execute(any(RedisCallback.class))).thenReturn("PONG");
    }

    private void setRedisConfig(LettuceClientConfiguration configuration, String password) {
        LettuceConnectionFactory factory = mock(LettuceConnectionFactory.class);
        when(factory.getClientConfiguration()).thenReturn(configuration);
        when(factory.getPassword()).thenReturn(password);
        when(redis.getConnectionFactory()).thenReturn(factory);
    }
}
