package external.transfer;

import external.common.exception.BusinessException;
import external.common.exception.CommonErrorCode;
import external.common.exception.ErrorResponse;
import external.transfer.dto.TransferCreateRequest;
import external.transfer.dto.TransferCreateResponse;
import external.transfer.dto.TransferHistoryResponse;
import external.transfer.dto.TransferReadResponse;
import external.transfer.dto.TransferResumeRequest;
import jakarta.validation.Valid;
import external.transfer.dto.LedgerResult;
import external.transfer.dto.BalanceCopyResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataAccessException;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.List;
import java.util.Map;

// 임시 API 계약. 팀 최종 REST 명세 확정 시 transfer 패키지 안에서 조정한다.
// 기존 SecurityConfig의 고객 경로와 JWT 필터를 그대로 사용한다. UPDATE/DELETE API는 없다.
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/customer/transfers")
public class TransferController {
    private final TransferService transferService;

    // POST /api/customer/transfers의 JSON 본문을 DTO로 바꾼 뒤 @Valid로 필수 항목을 검사한다.
    // Service에는 본문에서 읽은 계좌 정보와 인증 객체에서 읽은 회원 ID를 따로 전달한다.
    @PostMapping
    public TransferCreateResponse create(Authentication authentication,
                                          @Valid @RequestBody TransferCreateRequest request) {
        return transferService.create(getMemberId(authentication), request);
    }

    @PostMapping("/preflight")
    public Map<String, Object> preflight(Authentication authentication,
                                         @Valid @RequestBody TransferCreateRequest request) {
        transferService.preflight(getMemberId(authentication), request);
        return Map.of("requestNo", request.getRequestNo(), "ready", true);
    }

    // 처리중으로 남은 요청을 이어 간다. 새 요청번호를 만들지 않는다.
    @PostMapping("/{requestNo}/resume")
    public TransferCreateResponse resume(Authentication authentication, @PathVariable("requestNo") String requestNo,
                                         @RequestBody(required = false) TransferResumeRequest request) {
        return transferService.resume(getMemberId(authentication), requestNo,
                request == null ? null : request.getAccountPassword());
    }

    // 은행에 보내기 전인 요청을 고객이 취소한다.
    @PostMapping("/{requestNo}/cancel")
    public TransferReadResponse cancel(Authentication authentication, @PathVariable("requestNo") String requestNo) {
        return transferService.cancel(getMemberId(authentication), requestNo);
    }

    // 주소에서 요청번호를 읽고, 로그인한 고객의 입금·출금·이체 요청 한 건을 조회한다.
    @GetMapping("/{requestNo}")
    public TransferReadResponse read(Authentication authentication,
                                     @PathVariable("requestNo") String requestNo) {
        return transferService.read(getMemberId(authentication), requestNo);
    }

    // 예시 요청은 /api/customer/transfers?accountId=1&page=0&size=20이다.
    // accountId는 필수이고, page와 size를 생략하면 첫 페이지에서 최대 20건을 조회한다.
    @GetMapping
    public List<TransferReadResponse> readList(Authentication authentication,
                                               @RequestParam("accountId") Long accountId,
                                               @RequestParam(value = "page", defaultValue = "0") int page,
                                               @RequestParam(value = "size", defaultValue = "20") int size) {
        return transferService.readList(getMemberId(authentication), accountId, page, size);
    }

    // 두 원장 조회 API 모두 JWT에서 회원을 읽어 서버2에 전달한다.
    @GetMapping("/accounts/{accountId}/balance")
    public LedgerResult balance(Authentication authentication, @PathVariable("accountId") Long accountId) {
        return transferService.balance(getMemberId(authentication), accountId);
    }

    @GetMapping("/accounts/{accountId}/balance/copy")
    public BalanceCopyResponse balanceCopy(Authentication authentication, @PathVariable("accountId") Long accountId) {
        try {
            return transferService.balanceCopy(getMemberId(authentication), accountId);
        } catch (DataAccessException | TransactionException error) {
            // DB1 실패 시 DB2를 자동 호출하지 않는다. 트랜잭션 시작/종료 실패도 포함한다.
            throw new BusinessException(TransferErrorCode.BALANCE_COPY_UNAVAILABLE);
        }
    }

    @GetMapping("/accounts/{accountId}/entries")
    public List<LedgerResult> history(Authentication authentication, @PathVariable("accountId") Long accountId,
            @RequestParam(value = "beforeEntryId", required = false) Long before,
            @RequestParam(value = "size", defaultValue = "20") int size) {
        return transferService.history(getMemberId(authentication), accountId, before, size);
    }

    // 앱 화면의 통합 내역은 DB1 사본을 읽고, 기존 /entries는 DB2 커서 조회를 계속 사용한다.
    @GetMapping("/accounts/{accountId}/history")
    public List<TransferHistoryResponse> readHistory(Authentication authentication,
            @PathVariable("accountId") Long accountId, @RequestParam(value = "type", defaultValue = "전체") String type,
            @RequestParam(value = "page", defaultValue = "0") int page,
            @RequestParam(value = "size", defaultValue = "5") int size) {
        try {
            return transferService.readHistory(getMemberId(authentication), accountId, type, page, size);
        } catch (DataAccessException | TransactionException error) {
            throw new BusinessException(TransferErrorCode.HISTORY_UNAVAILABLE);
        }
    }

    @GetMapping("/accounts/{accountId}/history/entries/{txNo}")
    public TransferHistoryResponse readHistoryEntry(Authentication authentication,
            @PathVariable("accountId") Long accountId, @PathVariable("txNo") String txNo) {
        try {
            return transferService.readHistoryEntry(getMemberId(authentication), accountId, txNo);
        } catch (DataAccessException | TransactionException error) {
            throw new BusinessException(TransferErrorCode.HISTORY_UNAVAILABLE);
        }
    }

    // Authentication에는 Spring Security가 JWT를 확인한 뒤 만든 인증 정보가 들어 있다.
    // 인증 정보가 없으면 401, 인증은 됐지만 ROLE_CUSTOMER가 없으면 403을 반환한다.
    // getName()으로 읽는 JWT의 sub는 문자열이므로 서비스에 넘기기 전에 양수 Long으로 변환한다.
    private Long getMemberId(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()) {
            throw new BusinessException(CommonErrorCode.UNAUTHORIZED);
        }
        boolean customer = false;
        for (GrantedAuthority authority : authentication.getAuthorities()) {
            if ("ROLE_CUSTOMER".equals(authority.getAuthority())) {
                customer = true;
            }
        }
        if (!customer) {
            throw new BusinessException(CommonErrorCode.FORBIDDEN);
        }
        try {
            Long memberId = Long.valueOf(authentication.getName());
            if (memberId <= 0) {
                throw new BusinessException(CommonErrorCode.UNAUTHORIZED);
            }
            return memberId;
        } catch (NumberFormatException e) {
            throw new BusinessException(CommonErrorCode.UNAUTHORIZED);
        }
    }

    // accountId가 빠지거나 page=abc처럼 숫자로 바꿀 수 없으면 목록 메서드에 들어오기 전에 예외가 발생한다.
    // 이 두 예외를 이 Controller에서 공통 형식의 400 응답으로 바꾼다.
    @ExceptionHandler({MethodArgumentTypeMismatchException.class, MissingServletRequestParameterException.class})
    public ResponseEntity<ErrorResponse> handleQueryInput(Exception e) {
        return ErrorResponse.of(CommonErrorCode.INVALID_INPUT);
    }
}
