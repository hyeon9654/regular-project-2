package credit.config;

import java.time.Clock;
import java.time.ZoneId;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class BusinessTimeConfiguration {
    @Bean
    Clock businessClock(CreditProperties properties) {
        if (!"Asia/Seoul".equals(properties.businessZone())) {
            throw new IllegalStateException("CREDIT_BUSINESS_ZONE_REJECTED");
        }
        return Clock.system(ZoneId.of(properties.businessZone()));
    }
}
