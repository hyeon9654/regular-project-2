package credit.config;
import credit.integration.*;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import credit.identity.FinkIdentityAccess;
import java.time.Clock;

@Configuration(proxyBeanMethods=false) @Profile("fink-bridge") @org.springframework.scheduling.annotation.EnableScheduling
public class FinkFundingConfiguration {
    @Bean FinkFundingRepository finkFundingRepository(JdbcTemplate jdbc){return new FinkFundingRepository(jdbc);}
    @Bean FinkBankBooking bankBooking(JdbcTemplate jdbc,DataSourceTransactionManager manager,FinkPlatformClient client,Clock clock){return new FinkBankBooking(jdbc,manager,client,clock);}
    @Bean FinkLiveFinanceService liveFinance(JdbcTemplate jdbc,DataSourceTransactionManager manager,FinkIdentityAccess actors,FinkPlatformClient client,FinkBankBooking bank,Clock clock,Environment env){return new FinkLiveFinanceService(jdbc,manager,actors,client,bank,clock,env);}
    @Bean FinkFundingWorker finkFundingWorker(FinkFundingRepository repository,FinkBankBooking bank,FinkPlatformBoundary policy,Environment env){
        return new FinkFundingWorker(repository,bank,bank.booking(),i->{
            if(!"true".equals(env.getProperty("credit.funding.enabled","false")))throw FinkFundingWorker.unavailable();
        });
    }
    @Bean @org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name="credit.funding.worker-enabled",havingValue="true")
    credit.workflow.FinanceJobs finkFinanceJobs(FinkLiveFinanceService finance){return credit.workflow.FinanceJobs.forFink(finance);}
    @Bean @org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name="credit.funding.worker-enabled",havingValue="true")
    LivePoller livePoller(FinkFundingWorker worker,FinkLiveFinanceService finance,JdbcTemplate jdbc,Environment env){
        if(!"true".equals(env.getProperty("credit.funding.enabled","false"))||!"true".equals(env.getProperty("credit.platform.enabled","false"))||!Boolean.TRUE.equals(jdbc.queryForObject("SELECT to_regprocedure('credit.commit_live_funding(uuid,uuid,text,bytea,text)') IS NOT NULL",Boolean.class)))throw new IllegalStateException("Live funding dependencies missing");
        return new LivePoller(worker,finance);
    }
    public record LivePoller(FinkFundingWorker worker,FinkLiveFinanceService finance){
        @org.springframework.scheduling.annotation.Scheduled(fixedDelayString="${credit.funding.poll-ms:1000}") public void funding(){worker.runOnce();}
    }
}
