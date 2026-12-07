package com.bank.internal.account.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

// 계좌 개설 요청 (서버1 → 서버2)
public record AccountOpenRequest(
        @NotNull
        Long memberId,                            // 계좌 주인 회원 ID

        @NotBlank
        String passwordHash                       // 계좌 비밀번호 4자리의 BCrypt 해시 (서버1이 만듦)
) {
}