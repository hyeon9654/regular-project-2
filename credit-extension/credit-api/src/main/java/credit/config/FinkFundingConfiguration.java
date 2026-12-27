package credit.config;
import credit.integration.*;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.core.env.Environment;

@Configuration(proxyBeanMethods=false) @Profile("fink-bridge")
public class FinkFundingConfiguration {
    @Bean FinkFundingRepository finkFundingRepository(JdbcTemplate jdbc){return new FinkFundingRepository(jdbc);}
    @Bean FinkFundingWorker finkFundingWorker(FinkFundingRepository repository,Environment env){
        if("true".equals(env.getProperty("credit.funding.worker-enabled","false")))throw new IllegalStateException("Actual funding/booking adapters are not approved; automatic worker cannot be enabled");
        return new FinkFundingWorker(repository,FinkFundingWorker.unconfiguredBank(),FinkFundingWorker.unconfiguredBooking(),i->{throw FinkFundingWorker.unavailable();});
    }
}
