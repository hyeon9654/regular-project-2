package external.transfer;

import external.common.exception.BusinessException;
import external.common.exception.CommonErrorCode;
import external.transfer.dto.RecipientResponse;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.Optional;

@RestController
@RequestMapping("/api/customer/transfers/recipients")
public class RecipientController {
    public record Lookup(String accountNo) {}
    private final Optional<LedgerClient> client;
    private final RecipientLookupLimit limit;
    public RecipientController(Optional<LedgerClient> client,RecipientLookupLimit limit) { this.client=client; this.limit=limit; }
    private Long member(Jwt jwt) {
        if(jwt==null) throw new BusinessException(CommonErrorCode.UNAUTHORIZED);
        try { long id=Long.parseLong(jwt.getSubject()); if(id>0) return id; }
        catch(NumberFormatException ignored) { }
        throw new BusinessException(CommonErrorCode.UNAUTHORIZED);
    }
    private LedgerClient ledger() { return client.orElseThrow(()->new BusinessException(TransferErrorCode.RECIPIENT_UNAVAILABLE)); }
    @PostMapping("/lookup")
    public ResponseEntity<RecipientResponse> lookup(@AuthenticationPrincipal Jwt jwt,@RequestBody Lookup request) {
        Long member=member(jwt); limit.check(member);
        String no=request==null ? null : request.accountNo();
        if(no==null || no.length()>20 || !no.matches("[0-9]+(-[0-9]+)*")) throw new BusinessException(TransferErrorCode.INVALID_TO_ACCOUNT_NO);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ledger().recipient(member,no));
    }
    @GetMapping("/recent")
    public ResponseEntity<List<RecipientResponse>> recent(@AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ledger().recentRecipients(member(jwt)));
    }
}
