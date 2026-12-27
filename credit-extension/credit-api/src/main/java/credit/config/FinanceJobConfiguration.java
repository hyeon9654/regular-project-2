package credit.config;
import credit.workflow.*;
import org.springframework.context.annotation.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
@Configuration(proxyBeanMethods=false) @Profile("local-demo")
@org.springframework.scheduling.annotation.EnableScheduling
public class FinanceJobConfiguration {
 @Bean @ConditionalOnProperty(name="CREDIT_FINANCE_SCHEDULER_ENABLED",havingValue="true")
 FinanceJobs financeJobs(FinanceService finance){return new FinanceJobs(finance);}
}
