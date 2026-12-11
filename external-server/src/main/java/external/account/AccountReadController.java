package external.account;

import external.account.dto.AccountSummary;
import external.common.exception.BusinessException;
import external.common.exception.CommonErrorCode;
import external.common.exception.InternalErrorCode;
import external.transfer.LedgerClient;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import java.util.List;
import java.util.Optional;

@RestController
@RequiredArgsConstructor
public class AccountReadController {
    private final Optional<LedgerClient> ledger;

    @GetMapping("/api/customer/accounts")
    public ResponseEntity<List<AccountSummary>> list(@AuthenticationPrincipal Jwt jwt) {
        Long member;
        try {
            if (jwt == null) throw new NumberFormatException();
            member = Long.valueOf(jwt.getSubject());
            if (member <= 0) throw new NumberFormatException();
        } catch (NumberFormatException error) {
            throw new BusinessException(CommonErrorCode.UNAUTHORIZED);
        }
        List<AccountSummary> rows = ledger.orElseThrow(
                () -> new BusinessException(InternalErrorCode.LEDGER_DOWN)).accounts(member);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(rows);
    }
}
