package com.bank.external.incident;

import com.bank.external.common.exception.BusinessException;
import com.bank.external.common.exception.CommonErrorCode;
import com.bank.external.common.exception.ErrorResponse;
import com.bank.external.incident.dto.IncidentReadResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.List;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/customer/incidents")
public class IncidentController {
    private final IncidentService incidentService;

    @GetMapping
    public List<IncidentReadResponse> readList(
            Authentication authentication,
            @RequestParam(value = "page", defaultValue = "0") int page,
            @RequestParam(value = "size", defaultValue = "20") int size) {
        return incidentService.readList(getMemberId(authentication), page, size);
    }

    private Long getMemberId(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()) {
            throw new BusinessException(CommonErrorCode.UNAUTHORIZED);
        }
        if (authentication.getAuthorities().stream()
                .noneMatch(authority -> "ROLE_CUSTOMER".equals(authority.getAuthority()))) {
            throw new BusinessException(CommonErrorCode.FORBIDDEN);
        }
        try {
            long memberId = Long.parseLong(authentication.getName());
            if (memberId <= 0) {
                throw new BusinessException(CommonErrorCode.UNAUTHORIZED);
            }
            return memberId;
        } catch (NumberFormatException e) {
            throw new BusinessException(CommonErrorCode.UNAUTHORIZED);
        }
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ErrorResponse> handleQueryInput(MethodArgumentTypeMismatchException e) {
        return ErrorResponse.of(CommonErrorCode.INVALID_INPUT);
    }
}
