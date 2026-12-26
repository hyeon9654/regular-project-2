package credit.config;

import credit.contract.repository.ContractRepository;
import credit.contract.service.ContractService;
import credit.drawdown.repository.DrawdownRepository;
import credit.drawdown.service.*;
import credit.drawdown.domain.*;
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
    @Bean credit.interest.DailyInterestService dailyInterestService(JdbcTemplate jdbc,DataSourceTransactionManager manager,Clock clock) {
        return new credit.interest.DailyInterestService(jdbc,new TransactionTemplate(manager),clock);
    }
    @Bean credit.repayment.repository.RepaymentRepository repayments(JdbcTemplate jdbc) {
        return new credit.repayment.repository.RepaymentRepository(jdbc);
    }
    @Bean @org.springframework.context.annotation.Profile("!local-demo")
    credit.repayment.service.PrincipalRepaymentPolicy principalRepaymentPolicy() { return contract->false; }
    @Bean credit.repayment.service.RepaymentService repaymentService(ContractRepository contracts,
            credit.repayment.repository.RepaymentRepository operations,TrustedActorProvider actors,
            credit.repayment.service.PrincipalRepaymentPolicy policy,DataSourceTransactionManager manager) {
        return new credit.repayment.service.RepaymentService(contracts,operations,actors,policy,new TransactionTemplate(manager));
    }
    @Bean JdbcTemplate creditJdbc(DataSource source) { return new JdbcTemplate(source); }
    @Bean DataSourceTransactionManager creditTransactions(DataSource source) {
        var manager=new DataSourceTransactionManager(source);
        manager.setValidateExistingTransaction(true);
        return manager;
    }
    @Bean ContractRepository contracts(JdbcTemplate jdbc) { return new ContractRepository(jdbc); }
    @Bean ContractService contractService(ContractRepository repository, DataSourceTransactionManager manager, Clock clock) {
        return new ContractService(repository, new TransactionTemplate(manager), clock);
    }
    @Bean DrawdownRepository drawdowns(JdbcTemplate jdbc) { return new DrawdownRepository(jdbc); }
    @Bean @org.springframework.context.annotation.Profile("!local-demo")
    TrustedActorProvider trustedActorProvider() {
        return ()->{throw new DrawdownViolation(DrawdownError.UNVERIFIED_EXECUTION_CONTEXT);};
    }
    @Bean @org.springframework.context.annotation.Profile("!local-demo")
    EligibilityProvider eligibilityProvider() { return (member,contract)->null; }
    @Bean DrawdownService drawdownService(ContractRepository contracts,DrawdownRepository operations,
            TrustedActorProvider actors,EligibilityProvider eligibility,DataSourceTransactionManager manager,Clock clock) {
        return new DrawdownService(contracts,operations,actors,eligibility,new TransactionTemplate(manager),clock)
            .withMaturity(c->new JdbcTemplate(manager.getDataSource()).queryForObject("SELECT credit.effective_maturity(?::uuid)",java.sql.Date.class,c.contractId()).toLocalDate());
    }
}
