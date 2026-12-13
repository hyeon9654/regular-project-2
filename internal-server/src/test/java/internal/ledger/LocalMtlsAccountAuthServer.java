package internal.ledger;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.Map;

/** 실제 mTLS + 비밀번호 검증. 입금 승인만 격리 테스트 표에서 공급한다. */
@TestConfiguration(proxyBeanMethods = false)
@Import({LocalMtlsLedgerServer.class, LedgerStoreConfiguration.class})
public class LocalMtlsAccountAuthServer {
    @Bean LedgerDepositVerifier depositFixture(JdbcTemplate jdbc) {
        return (reference, member, account, amount) -> Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM test_deposit_approval WHERE reference=? AND member_id=? AND account_id=? AND amount=?)",
                Boolean.class, reference, member, account, amount)) ? "격리 테스트" : null;
    }
    public static void main(String[] args) {
        var application = new SpringApplication(LedgerTestConfiguration.class, LocalMtlsAccountAuthServer.class);
        application.setDefaultProperties(Map.of("fink.ledger.write.enabled", "true", "fink.ledger.store.enabled", "true",
                "fink.ledger.account-auth.enabled", "true"));
        application.run(args);
    }
}
