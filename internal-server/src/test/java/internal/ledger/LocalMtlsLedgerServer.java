package internal.ledger;

import internal.security.SecurityConfig;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.web.authentication.preauth.PreAuthenticatedAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.Map;

// 테스트 클래스패스에서만 검증기를 등록하고 팀의 X.509 필터로 인증한다.
@TestConfiguration(proxyBeanMethods = false)
@Import({LedgerController.class, SecurityConfig.class, LocalMtlsLedgerServer.TransportFixture.class})
public class LocalMtlsLedgerServer {
    public static void main(String[] args) {
        SpringApplication.run(new Class<?>[]{LedgerTestConfiguration.class, LocalMtlsLedgerServer.class}, args);
    }

    @Bean
    LedgerCallerVerifier verifiedMtlsMember(HttpServletRequest request) {
        return auth -> {
            if (!(auth instanceof PreAuthenticatedAuthenticationToken) || !auth.isAuthenticated()
                    || !"external-server".equals(auth.getName()) || !request.isUserInRole("SERVER")
                    || request.getHeader("Authorization") != null) {
                return null;
            }
            try {
                return Long.valueOf(request.getHeader("X-Fink-Member"));
            } catch (NumberFormatException ignored) {
                return null;
            }
        };
    }

    @RestController
    static class TransportFixture {
        @GetMapping(value = "/internal/ledger/accounts/9900001/balance", params = "!followed")
        ResponseEntity<Map<String, Long>> redirect() {
            return ResponseEntity.status(HttpStatus.FOUND)
                    .location(URI.create("/internal/ledger/accounts/9900001/balance?followed=1"))
                    .body(Map.of("accountId", 9900001L, "balanceAfter", 0L));
        }

        @GetMapping(value = "/internal/ledger/accounts/9900001/balance", params = "followed")
        Map<String, Long> redirectTarget() {
            return Map.of("accountId", 9900001L, "balanceAfter", 0L);
        }

        @GetMapping("/internal/ledger/accounts/9900002/balance")
        Map<String, Long> slowResponse() throws InterruptedException {
            Thread.sleep(9_000);
            return Map.of("accountId", 9900002L, "balanceAfter", 0L);
        }
    }
}
