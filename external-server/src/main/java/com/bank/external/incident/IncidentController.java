package com.bank.external.incident;

import com.bank.external.common.exception.BusinessException;
import com.bank.external.common.exception.CommonErrorCode;
import com.bank.external.common.exception.ErrorResponse;
import com.bank.external.common.log.LoginPerson;
import com.bank.external.incident.dto.IncidentDto;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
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

    // 로그인 고객 사건 목록 조회 
    @GetMapping
    public List<IncidentDto> readList(
            @RequestParam(value = "page", defaultValue = "0") int page,
            @RequestParam(value = "size", defaultValue = "20") int size) {
        Long memberId;
        try {
            memberId = LoginPerson.findNow().memberId();
        } catch (NumberFormatException e) {
            throw new BusinessException(CommonErrorCode.UNAUTHORIZED);
        }
        if (memberId == null || memberId <= 0) {
            throw new BusinessException(CommonErrorCode.UNAUTHORIZED);
        }
        return incidentService.readList(memberId, page, size);
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ErrorResponse> handleQueryInput(MethodArgumentTypeMismatchException e) {
        return ErrorResponse.of(CommonErrorCode.INVALID_INPUT);
    }
}
