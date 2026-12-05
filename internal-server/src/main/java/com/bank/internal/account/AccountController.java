package com.bank.internal.account;

import com.bank.internal.account.dto.AccountOpenRequest;
import com.bank.internal.account.dto.AccountOpenResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;import org.springframework.web.bind.annotation.*;

// 계좌 API (서버1만 부름, /internal/** 는 서버1 인증서만 통과)
@RestController
@RequiredArgsConstructor
@RequestMapping("/internal/accounts")
class AccountController {

    private final AccountService accountService;

    // 계좌 개설
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)                // 항상 201 (새로 만듦)
    public AccountOpenResponse openAccount(@Valid @RequestBody AccountOpenRequest request) {
        return accountService.openAccount(request);    // 돌려준 값이 그대로 JSON 응답
    }
}