package credit.config;
import credit.integration.*;
import credit.identity.FinkIdentityAccess;
import java.time.Clock;
import org.springframework.context.annotation.*;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.ssl.SslBundles;

@Configuration(proxyBeanMethods=false) @Profile("fink-bridge")
public class FinkPlatformConfiguration {
    @Bean FinkPlatformClient platformClient(Environment env,ObjectProvider<SslBundles> bundles){return new FinkPlatformClient(env,bundles);}
    @Bean FinkRestrictionReader platformReader(FinkPlatformClient client,JdbcTemplate jdbc,Clock clock){return new FinkRestrictionReader(client,jdbc,clock);}
    @Bean FinkPlatformBoundary platformBoundary(FinkRestrictionReader reader,Clock clock){return new FinkPlatformBoundary(reader,clock);}
    @Bean FinkAgreementService finkAgreement(JdbcTemplate jdbc,DataSourceTransactionManager manager,FinkIdentityAccess actors,FinkPlatformClient client,FinkPlatformBoundary boundary,Environment env,Clock clock){return new FinkAgreementService(jdbc,manager,actors,client,boundary,env,clock);}
}
