package internal.ledger;

import internal.ledger.dto.LedgerEntryResponse;
import internal.ledger.dto.LedgerPosting;
import internal.ledger.dto.LedgerTransferRequest;
import jakarta.persistence.PersistenceException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.TransactionSystemException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@RestController
@RequestMapping("/internal/ledger")
public class LedgerController {
    private final LedgerService service;
    private final Optional<LedgerCallerVerifier> callerVerifier;
    private final boolean writeEnabled;

    public LedgerController(LedgerService service, Optional<LedgerCallerVerifier> callerVerifier,
                            @Value("${fink.ledger.write.enabled:false}") boolean writeEnabled) {
        this.service = service;
        this.callerVerifier = callerVerifier;
        this.writeEnabled = writeEnabled;
    }

    // 서버1 신원과 전달된 회원을 확인한 뒤에만 원장 서비스에 쓰기 요청을 넘긴다.
    @PostMapping("/recipients/lookup")
    public ResponseEntity<internal.ledger.dto.LedgerRecipient> recipient(Authentication authentication,
            @RequestBody LedgerService.RecipientLookup request) {
        requireTrustedMember(authentication);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.recipient(request==null ? null : request.accountNo()));
    }

    @GetMapping("/recipients/recent")
    public ResponseEntity<List<internal.ledger.dto.LedgerRecipient>> recentRecipients(Authentication authentication) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.recentRecipients(requireTrustedMember(authentication)));
    }

    @PostMapping("/transfers")
    public LedgerEntryResponse create(Authentication authentication, @RequestBody LedgerTransferRequest request) {
        Long member = requireTrustedMember(authentication);
        // 읽기용 인증기 등록이나 요청 저장소 설정만으로는 원장 쓰기를 열지 않는다.
        if (!writeEnabled) throw new LedgerException(LedgerErrorCode.LEDGER_NOT_READY);
        return service.create(member, request);
    }

    @GetMapping("/accounts/{accountId}/balance")
    public LedgerEntryResponse readBalance(Authentication authentication, @PathVariable("accountId") Long accountId) {
        return service.readBalance(requireTrustedMember(authentication), accountId);
    }

    @GetMapping("/accounts/{accountId}/entries")
    public List<LedgerEntryResponse> readHistory(Authentication authentication,
                                                 @PathVariable("accountId") Long accountId,
                                                 @RequestParam(value = "beforeEntryId", required = false) Long beforeEntryId,
                                                 @RequestParam(value = "size", defaultValue = "20") int size) {
        return service.readHistory(requireTrustedMember(authentication), accountId, beforeEntryId, size);
    }

    @GetMapping("/accounts/{accountId}/requests/{requestNo}")
    public LedgerEntryResponse readRequest(Authentication authentication, @PathVariable("accountId") Long accountId,
                                           @PathVariable("requestNo") String requestNo) {
        return service.readRequest(requireTrustedMember(authentication), accountId, requestNo);
    }

    @GetMapping("/accounts/{accountId}/requests/{requestNo}/posting")
    public ResponseEntity<LedgerPosting> readPosting(Authentication authentication,
            @PathVariable("accountId") Long accountId, @PathVariable("requestNo") String requestNo) {
        LedgerPosting posting = service.readPosting(requireTrustedMember(authentication), accountId, requestNo);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(posting);
    }

    private Long requireTrustedMember(Authentication authentication) {
        // 호출 검증기가 등록된 경우에만 인증 객체와 회원 ID를 검사한다.
        if (callerVerifier.isEmpty()) {
            throw new LedgerException(LedgerErrorCode.LEDGER_NOT_READY);
        }
        if (authentication == null || !authentication.isAuthenticated()) {
            throw new LedgerException(LedgerErrorCode.UNTRUSTED_CALLER);
        }
        LedgerCallerVerifier verifier = callerVerifier.get();
        Long memberId = verifier.findTrustedMemberId(authentication);
        if (memberId == null || memberId <= 0) {
            throw new LedgerException(LedgerErrorCode.UNTRUSTED_CALLER);
        }
        return memberId;
    }

    @ExceptionHandler(LedgerException.class)
    public ResponseEntity<Map<String, String>> handleLedgerError(LedgerException error) {
        return errorResponse(error.getErrorCode());
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class})
    public ResponseEntity<Map<String, String>> handleInvalidInput() {
        return errorResponse(LedgerErrorCode.INVALID_INPUT);
    }

    @ExceptionHandler({DataAccessException.class, TransactionSystemException.class, PersistenceException.class})
    public ResponseEntity<Map<String, String>> handleDatabaseError(RuntimeException error) {
        // PostgreSQL 충돌에서는 해당 트랜잭션이 이미 끝난 뒤 같은 요청번호로 새로 요청하도록 응답한다.
        Throwable cause = error;
        while (cause != null) {
            if (cause instanceof SQLException) {
                SQLException sqlError = (SQLException) cause;
                String state = sqlError.getSQLState();
                if ("40001".equals(state) || "40P01".equals(state) || "23505".equals(state)) {
                    return errorResponse(LedgerErrorCode.LEDGER_RETRY);
                }
            }
            cause = cause.getCause();
        }
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(Map.of("code", "LEDGER_STORAGE_ERROR", "message", "원장 요청을 처리할 수 없습니다"));
    }

    private ResponseEntity<Map<String, String>> errorResponse(LedgerErrorCode error) {
        return ResponseEntity.status(error.getStatus())
                .body(Map.of("code", error.name(), "message", error.getMessage()));
    }
}
