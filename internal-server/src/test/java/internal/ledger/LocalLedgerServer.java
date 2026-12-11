package internal.ledger;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;

import java.util.Map;

import static org.springframework.security.config.Customizer.withDefaults;

// 테스트 클래스패스에서만 실행한다. 운영 JAR에는 승인 픽스처와 로컬 인증 설정이 포함되지 않는다.
@TestConfiguration(proxyBeanMethods = false)
// 새로운 개념: @Import는 지정한 클래스만 구성에 추가한다.
// 웹 검증에서 실제 원장 API와 JDBC 요청 저장소를 사용하기 위해 두 클래스를 등록한다.
@Import({LedgerController.class, LedgerStoreConfiguration.class})
public class LocalLedgerServer {
    public static void main(String[] args) {
        // ===== 기존 코드 =====
        // 운영 서버2와 테스트용 Bean을 함께 시작했다.
        // SpringApplication application = new SpringApplication(InternalApplication.class, LocalLedgerServer.class);
        // ===== 변경 이유 =====
        // 취합 후에는 운영 mTLS 체인과 Basic 테스트 체인이 모두 전체 요청을 검사해 서버가 기동되지 않는다.
        // ===== 변경된 코드 =====
        // 원장 테스트 구성과 이 클래스에 정의된 인증·승인 픽스처를 시작한다.
        SpringApplication application = new SpringApplication(LedgerTestConfiguration.class, LocalLedgerServer.class);
        application.setDefaultProperties(Map.of("fink.ledger.store.enabled", "true", "fink.ledger.write.enabled", "true"));
        application.run(args);
    }

    @Bean
    LedgerDepositVerifier approvedFixture(JdbcTemplate jdbc) {
        return (reference, member, account, amount) -> {
            Boolean approved = jdbc.queryForObject("""
                    SELECT EXISTS (SELECT 1 FROM test_deposit_approval
                    WHERE reference = ? AND member_id = ? AND account_id = ? AND amount = ?)
                    """, Boolean.class, reference, member, account, amount);
            return Boolean.TRUE.equals(approved) ? "테스트" : null;
        };
    }

    @Bean
    UserDetailsService serviceAccount() {
        String secret = System.getenv("FINK_LOCAL_SERVICE_SECRET");
        if (secret == null || secret.length() < 32) throw new IllegalStateException("서비스 인증 정보 누락");
        String hash = PasswordEncoderFactories.createDelegatingPasswordEncoder().encode(secret);
        return new InMemoryUserDetailsManager(User.withUsername("fink-external").password(hash)
                .roles("LEDGER_CALLER").build());
    }

    @Bean
    SecurityFilterChain localSecurity(HttpSecurity http) {
        return http.sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .csrf(csrf -> csrf.ignoringRequestMatchers(r -> r.getHeader("Authorization") != null))
                .httpBasic(withDefaults())
                .authorizeHttpRequests(r -> r.requestMatchers("/internal/ledger/**").hasRole("LEDGER_CALLER")
                        .anyRequest().denyAll()).build();
    }

    @Bean
    LedgerCallerVerifier verifiedMember(HttpServletRequest request) {
        return auth -> {
            if (!"fink-external".equals(auth.getName()) || !request.isUserInRole("LEDGER_CALLER")) return null;
            try {
                return Long.valueOf(request.getHeader("X-Fink-Member"));
            } catch (NumberFormatException ignored) {
                return null;
            }
        };
    }
}
