package credit.config;

import credit.contract.repository.ContractRepository;
import credit.contract.service.ContractService;
import java.time.Clock;
import javax.sql.DataSource;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = {"credit.infrastructure-enabled", "credit.database-enabled"}, havingValue = "true")
public class ContractConfiguration {
    @Bean JdbcTemplate creditJdbc(DataSource source) { return new JdbcTemplate(source); }
    @Bean DataSourceTransactionManager creditTransactions(DataSource source) { return new DataSourceTransactionManager(source); }
    @Bean ContractRepository contracts(JdbcTemplate jdbc) { return new ContractRepository(jdbc); }
    @Bean ContractService contractService(ContractRepository repository, DataSourceTransactionManager manager, Clock clock) {
        return new ContractService(repository, new TransactionTemplate(manager), clock);
    }
}
