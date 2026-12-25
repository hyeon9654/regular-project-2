package external.transfer;

import external.ExternalApplication;
import external.config.JwtConfig;
import external.queue.LedgerQueue;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.AutoConfigurationPackage;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.FilterType;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;
import org.springframework.jdbc.core.JdbcTemplate;

// Test entry point only. No staff signup/PC beans, no operational write configuration.
@TestConfiguration(proxyBeanMethods = false)
@EnableAutoConfiguration
@AutoConfigurationPackage(basePackageClasses = ExternalApplication.class)
@EnableJpaAuditing
@ComponentScan(basePackages = {"external.common", "external.security"},
        excludeFilters = @ComponentScan.Filter(type = FilterType.REGEX,
                pattern = "external.security.MarketSecurityIntegrationTest.*"))
@Import({JwtConfig.class, LedgerQueue.class, LedgerClient.class, TransferController.class, TransferService.class,
        external.account.AccountReadController.class, RecipientController.class, RecipientLookupLimit.class,
        LedgerCopySync.class, LedgerCopyBatchStore.class, CopySyncFixture.class, LedgerTransferHttpClient.class})
public class LocalStreamsTransferServer {
    @Bean TransferJournal journal(JdbcTemplate jdbc, TransferRepository repository) {
        return new TransferJournal(jdbc, repository);
    }
    @Bean TransferExecution execution(TransferJournal journal, LedgerClient client) {
        var normalChecks = new java.util.concurrent.atomic.AtomicInteger();
        // Explicit mock FDS approval for transport/ledger regression, never an operational approval.
        return new TransferExecution(journal, client, (member, request) -> {
            String number = request.getRequestNo();
            if ("ST-FDS-HELD".equals(number)) throw new external.common.exception.BusinessException(TransferErrorCode.FDS_HELD);
            if ("ST-FDS-EXPIRED".equals(number)) return java.time.Instant.now().minusSeconds(1);
            if ("ST-TRANSFER".equals(number) && normalChecks.getAndIncrement() == 0) {
                throw new external.common.exception.BusinessException(TransferErrorCode.FDS_PENDING);
            }
            return java.time.Instant.now().plusSeconds(300);
        });
    }
    public static void main(String[] args) { SpringApplication.run(LocalStreamsTransferServer.class, args); }
}
