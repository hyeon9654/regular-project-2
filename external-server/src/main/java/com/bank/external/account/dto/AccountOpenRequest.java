package com.bank.external.account.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

// 계좌 개설 요청 (앱 → 서버1)
public record AccountOpenRequest(
        @NotBlank
        @Pattern(regexp = "\\d{6}")               // 숫자 6자리
        String pin,                               // 간편비밀번호 (본인 확인용)

        @NotBlank
        @Pattern(regexp = "\\d{4}")               // 숫자 4자리
        String accountPassword                    // 새 계좌 비밀번호
) {
}