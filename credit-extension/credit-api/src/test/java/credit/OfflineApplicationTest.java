package credit;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest @AutoConfigureMockMvc @ActiveProfiles("test")
class OfflineApplicationTest {
    @Autowired MockMvc mvc;
    @Autowired ApplicationContext context;

    @TestConfiguration static class FixedTime {
        @Bean @Primary Clock fixedClock() {
            return Clock.fixed(Instant.parse("2026-12-25T15:01:00Z"), ZoneId.of("Asia/Seoul"));
        }
    }

    @Test void healthUsesInjectedSeoulClock() throws Exception {
        mvc.perform(get("/health")).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.businessDate").value("2026-12-26"));
    }
    @Test void readinessDoesNotPretendDatabaseWasTested() throws Exception {
        mvc.perform(get("/health/ready")).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value("NOT_CONFIGURED"));
    }
    @Test void noInfrastructureBeansAreCreated() {
        assertThat(context.getBeansOfType(DataSource.class)).isEmpty();
        assertThat(context.getBeansOfType(RedisConnectionFactory.class)).isEmpty();
        assertThat(context.getBeansOfType(Flyway.class)).isEmpty();
        assertThat(context.getBeansOfType(credit.contract.repository.ContractRepository.class)).isEmpty();
        assertThat(context.getBeansOfType(credit.contract.service.ContractService.class)).isEmpty();
        assertThat(context.getBeansOfType(credit.drawdown.service.DrawdownService.class)).isEmpty();
    }
    @Test void unimplementedFinancialApisAreDenied() throws Exception {
        mvc.perform(get("/api/customer/credit/contracts")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }
}
