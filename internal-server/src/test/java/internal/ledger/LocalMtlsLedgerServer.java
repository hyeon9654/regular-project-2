package internal.ledger;

import internal.security.SecurityConfig;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.Map;

// 운영 검증기와 팀의 X.509 필터를 함께 사용한다.
@TestConfiguration(proxyBeanMethods = false)
@Import({internal.account.AccountReadFixture.class, LedgerCopyController.class, LedgerCopySource.class, LedgerController.class, SecurityConfig.class, ServerCallerChecker.class, LocalMtlsLedgerServer.TransportFixture.class})
public class LocalMtlsLedgerServer {
    public static void main(String[] args) {
        SpringApplication.run(new Class<?>[]{LedgerTestConfiguration.class, LocalMtlsLedgerServer.class}, args);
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
