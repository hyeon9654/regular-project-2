package internal.ledger;

import internal.queue.QueueJson;
import internal.queue.QueueWorker;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

// Test classpath only: real Worker, services, PostgreSQL and BCrypt; fixed deposit approval fixture.
@TestConfiguration(proxyBeanMethods = false)
@Import({LedgerTestConfiguration.class, LedgerStoreConfiguration.class, QueueJson.class, QueueWorker.class,
        SendMoneyHandler.class, FindBalanceHandler.class, FindHistoryHandler.class, FindPostingHandler.class,
        FindRecipientHandler.class, FindRecentHandler.class, LedgerCopySource.class,
        CopyRangeHandler.class, CopyAccountsHandler.class, CopyEntriesHandler.class,
        LedgerTransferController.class, internal.security.SecurityConfig.class,
        internal.common.exception.GlobalExceptionHandler.class})
@ComponentScan(basePackages = "internal.account", useDefaultFilters = false,
        includeFilters = @ComponentScan.Filter(type = FilterType.REGEX, pattern = "internal.account.FindAccountsHandler"))
public class LocalStreamsLedgerServer {
    @Bean LedgerDepositVerifier approval(JdbcTemplate jdbc) {
        return (reference, member, account, amount) -> Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS(SELECT 1 FROM test_deposit_approval WHERE reference=? AND member_id=? AND account_id=? AND amount=?)",
                Boolean.class, reference, member, account, amount)) ? "isolated fixture" : null;
    }
    public static void main(String[] args) {
        SpringApplication.run(LocalStreamsLedgerServer.class, args);
    }
}
