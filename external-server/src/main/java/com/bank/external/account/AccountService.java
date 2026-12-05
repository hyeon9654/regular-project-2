package com.bank.external.account;

import com.bank.external.account.dto.AccountOpenRequest;
import com.bank.external.account.dto.AccountOpenResponse;
import com.bank.external.account.dto.InternalAccountRequest;
import com.bank.external.account.dto.InternalAccountResponse;
import com.bank.external.auth.PinCheckService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

// 고객 계좌 개설 (PIN 확인 → 비밀번호 해시 → 서버2에 계좌 추가)
@Service
@RequiredArgsConstructor
class AccountService {

    private final PinCheckService pinCheckService;                    // 간편비밀번호 확인 (실패 횟수,잠금 포함)
    private final PasswordEncoder passwordEncoder;
    private final AccountSendService accountSendService;              // 서버2에 계좌 개설 보내기

    // 계좌 개설 (서버2를 부르므로 @Transactional을 붙이지 않음)
    public AccountOpenResponse openAccount(Long memberId, AccountOpenRequest request) {
        pinCheckService.checkPin(memberId, request.pin());            // 1. 본인 확인 (틀리면 여기서 에러)

        String passwordHash = passwordEncoder.encode(request.accountPassword());   // 2. 4자리 → 해시 (원래 값은 안 보냄)

        InternalAccountResponse account = accountSendService.addAccount(
                new InternalAccountRequest(memberId, passwordHash));  // 3. 서버2에 계좌 추가

        return new AccountOpenResponse(account.accountNo(), 0L);      // 4. 새 계좌라 잔액 0
    }
}