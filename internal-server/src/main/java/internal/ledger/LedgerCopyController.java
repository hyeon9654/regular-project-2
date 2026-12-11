package internal.ledger;

import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.HttpStatus;
import java.util.Optional;
import java.util.Map;

@RestController
@RequestMapping("/internal/ledger/copies")
@RequiredArgsConstructor
public class LedgerCopyController {
    private final LedgerCopySource source;
    private final Optional<LedgerCallerVerifier> verifier;
    private void authorize(Authentication auth) {
        if (verifier.isEmpty() || !verifier.get().isTrustedServer(auth))
            throw new LedgerException(LedgerErrorCode.UNTRUSTED_CALLER);
    }
    @GetMapping("/bounds")
    public ResponseEntity<?> bounds(Authentication auth) {
        authorize(auth);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(source.bounds());
    }
    @GetMapping("/{kind:accounts|entries}")
    public ResponseEntity<?> page(Authentication auth, @PathVariable("kind") String kind,
            @RequestParam("after") long after, @RequestParam("upper") long upper,
            @RequestParam(value="size", defaultValue="200") int size) {
        authorize(auth);
        if (after < 0 || upper < after || size < 1 || size > 500)
            return ResponseEntity.badRequest().body(Map.of("code", "INVALID_INPUT"));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(
                kind.equals("accounts") ? source.accounts(after,upper,size) : source.entries(after,upper,size));
    }

    @ExceptionHandler(LedgerException.class)
    public ResponseEntity<?> untrusted(LedgerException error) {
        return ResponseEntity.status(error.getErrorCode().getStatus())
                .body(Map.of("code", error.getErrorCode().name()));
    }

    @ExceptionHandler({org.springframework.web.method.annotation.MethodArgumentTypeMismatchException.class,
            org.springframework.web.bind.MissingServletRequestParameterException.class})
    public ResponseEntity<?> invalidInput() {
        return ResponseEntity.badRequest().body(Map.of("code", "INVALID_INPUT"));
    }

    @ExceptionHandler({org.springframework.dao.DataAccessException.class,
            org.springframework.transaction.TransactionException.class})
    public ResponseEntity<?> unavailable() {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of("code", "LEDGER_STORAGE_ERROR"));
    }
}
