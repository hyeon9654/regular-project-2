package internal.account;

import internal.account.dto.AccountSummary;
import internal.ledger.LedgerCallerVerifier;
import internal.ledger.LedgerRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataAccessException;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@RestController
@RequiredArgsConstructor
public class AccountReadController {
    private final LedgerRepository repository;
    private final Optional<LedgerCallerVerifier> verifier;

    @GetMapping("/internal/accounts")
    public ResponseEntity<?> list(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()) {
            return untrusted();
        }
        Long member = verifier.map(v -> v.findTrustedMemberId(authentication)).orElse(null);
        if (member == null || member <= 0) {
            return untrusted();
        }
        try {
            List<AccountSummary> rows = repository.findOwnedAccounts(member);
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(rows);
        } catch (DataAccessException | TransactionException error) {
            return ResponseEntity.status(503).body(Map.of("code", "LEDGER_STORAGE_ERROR",
                    "message", "계좌 목록을 현재 조회할 수 없습니다"));
        }
    }

    private ResponseEntity<?> untrusted() {
        return ResponseEntity.status(403).body(Map.of("code", "UNTRUSTED_CALLER",
                "message", "인증된 서버와 회원 정보가 필요합니다"));
    }
}
