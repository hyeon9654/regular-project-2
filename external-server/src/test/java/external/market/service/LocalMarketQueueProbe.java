package external.market.service;

import external.ai.AiJobs;
import external.market.MarketRedis;
import external.market.model.repository.*;
import io.lettuce.core.RedisClient;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import tools.jackson.databind.json.JsonMapper;

import javax.sql.DataSource;
import java.time.LocalDateTime;
import java.util.Map;

import static org.mockito.Mockito.mock;

/** Disposable PostgreSQL/Redis probe; not a production entry point or approval fixture. */
public class LocalMarketQueueProbe {
    @Configuration
    @EnableTransactionManagement
    static class Fixture {
        @Bean DataSource dataSource() {
            String url = System.getenv("FINK_MARKET_TEST_JDBC");
            if (url == null || !url.startsWith("jdbc:postgresql://127.0.0.1:")) {
                throw new IllegalArgumentException("A disposable loopback database is required");
            }
            return new DriverManagerDataSource(url, "fink_market_test", System.getenv("FINK_MARKET_TEST_PASSWORD"));
        }
        @Bean JdbcTemplate jdbc(DataSource source) { return new JdbcTemplate(source); }
        @Bean DataSourceTransactionManager transactionManager(DataSource source) {
            return new DataSourceTransactionManager(source);
        }
        @Bean JsonMapper json() { return JsonMapper.builder().build(); }
        @Bean AiJobs jobs(JsonMapper json) { return new AiJobs(System.getenv("AI_JOBS_REDIS_URL"), json); }
        @Bean MarketRedis marketRedis() { return new MarketRedis(System.getenv("AI_JOBS_REDIS_URL")); }
        @Bean MarketJobService marketJobs(AiJobs jobs, JdbcTemplate jdbc) { return new MarketJobService(jobs, jdbc); }
        @Bean IssueService issues(MarketJobService marketJobs) {
            // No issue/message payload is supplied. Only the real run INSERT/transaction/ack path is exercised.
            return new IssueService(mock(RunRepository.class), mock(IssueRepository.class),
                    mock(CitationRepository.class), mock(MessageRepository.class), mock(TelegramService.class), marketJobs);
        }
        @Bean MarketJobResults results(AiJobs jobs, MarketRedis marketRedis, IssueService issues, JsonMapper json) {
            return new MarketJobResults(jobs, marketRedis, issues, mock(FeedbackService.class), json);
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    public static void main(String[] args) throws Exception {
        try (var context = new AnnotationConfigApplicationContext(Fixture.class)) {
            var issues = context.getBean(IssueService.class);
            var jobs = context.getBean(AiJobs.class);
            var results = context.getBean(MarketJobResults.class);
            var jdbc = context.getBean(JdbcTemplate.class);
            check(issues.start(LocalDateTime.of(2026, 12, 11, 7, 5)), "Java market submission");
            check(!issues.start(LocalDateTime.of(2026, 12, 11, 16, 5)), "Only one active market job");
            System.out.println("MARKET_SUBMITTED");
            Map<String, String> record = Map.of();
            for (int attempt = 0; attempt < 300; attempt++) {
                record = jobs.read("market", "active");
                if ("SUCCEEDED".equals(record.get("status"))) break;
                Thread.sleep(100);
            }
            check("SUCCEEDED".equals(record.get("status")), "Python worker result");
            jdbc.execute("CREATE FUNCTION market.fail_run() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN RAISE EXCEPTION 'disposable insert failure'; END; $$");
            jdbc.execute("CREATE TRIGGER fail_run BEFORE INSERT ON market.run FOR EACH ROW EXECUTE FUNCTION market.fail_run()");
            results.consume();
            check(jdbc.queryForObject("SELECT count(*) FROM market.run", Integer.class) == 0, "Failed transaction rolled back");
            check(!jobs.read("market", "active").isEmpty(), "Failed DB write must not acknowledge Redis");
            jdbc.execute("DROP TRIGGER fail_run ON market.run");
            results.consume();
            check(jdbc.queryForObject("SELECT count(*) FROM market.run", Integer.class) == 1, "Retry committed once");
            check(jobs.read("market", "active").isEmpty(), "Acknowledgment follows DB commit");
            var client = RedisClient.create(System.getenv("AI_JOBS_REDIS_URL"));
            try (var connection = client.connect()) {
                // Simulate a process stopping after DB commit but before the Redis acknowledgment.
                connection.sync().hset("ai:jobs:market:job:active", record);
                results.consume();
                check(jdbc.queryForObject("SELECT count(*) FROM market.run", Integer.class) == 1, "Commit-before-ack replay is idempotent");
                check(jobs.read("market", "active").isEmpty(), "Replay acknowledged");
            } finally {
                client.shutdown();
            }
            System.out.println("MARKET_QUEUE_PASS Java/Python/Redis/PostgreSQL, rollback, retry, commit-before-ack replay");
        }
    }
}
