package com.bank.external.transfer;

import com.bank.external.common.exception.BusinessException;
import com.bank.external.common.exception.CommonErrorCode;
import com.bank.external.common.exception.ErrorResponse;
import com.bank.external.transfer.dto.TransferCreateRequest;
import com.bank.external.transfer.dto.TransferCreateResponse;
import com.bank.external.transfer.dto.TransferReadResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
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

// 임시 API 계약. 팀 최종 REST 명세 확정 시 transfer 패키지 안에서 조정한다.
// 기존 SecurityConfig의 고객 경로와 JWT 필터를 그대로 사용한다. UPDATE/DELETE API는 없다.
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/customer/transfers")
public class TransferController {
    private final TransferService transferService;

    @PostMapping
    public TransferCreateResponse create(Authentication authentication,
                                          @Valid @RequestBody TransferCreateRequest request) {
        return transferService.create(getMemberId(authentication), request);
    }

    @GetMapping("/{requestNo}")
    public TransferReadResponse read(Authentication authentication,
                                     @PathVariable("requestNo") String requestNo) {
        return transferService.read(getMemberId(authentication), requestNo);
    }

    @GetMapping
    public List<TransferReadResponse> readList(Authentication authentication,
                                               @RequestParam("accountId") Long accountId,
                                               @RequestParam(value = "page", defaultValue = "0") int page,
                                               @RequestParam(value = "size", defaultValue = "20") int size) {
        return transferService.readList(getMemberId(authentication), accountId, page, size);
    }

    // 새로운 개념: Authentication은 기존 JWT 필터가 검증한 로그인 정보다.
    // 기존 JWT 인증에서 getName()은 sub다. 숫자 회원 ID를 본문/쿼리로 받지 않는다.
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

    // 기존 공통 처리기를 수정하지 않고 이 Controller의 쿼리 형식 오류만 400으로 변환한다.
    @ExceptionHandler({MethodArgumentTypeMismatchException.class, MissingServletRequestParameterException.class})
    public ResponseEntity<ErrorResponse> handleQueryInput(Exception e) {
        return ErrorResponse.of(CommonErrorCode.INVALID_INPUT);
    }
}
