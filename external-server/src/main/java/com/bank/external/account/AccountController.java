package com.bank.external.account;

import com.bank.external.account.dto.AccountOpenRequest;
import com.bank.external.account.dto.AccountOpenResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

// 고객 계좌 API (/api/customer/** 는 CUSTOMER 토큰만 통과)
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/customer/accounts")
class AccountController {

    private final AccountService accountService;

    // 계좌 개설 (성공하면 201 + 계좌번호·잔액)
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)                                // 새로 만들었으니 201
    public AccountOpenResponse openAccount(
            @AuthenticationPrincipal Jwt jwt,                          // @AuthenticationPrincipal: 로그인한 사람 정보(여기선 토큰)를 꺼내 줌
            @Valid @RequestBody AccountOpenRequest request) {          // 앱이 보낸 pin·accountPassword (형식 검사)
        Long memberId = Long.valueOf(jwt.getSubject());                // 토큰 sub = 회원 번호 (앱이 보낸 값은 안 믿음)
        return accountService.openAccount(memberId, request);
    }
}