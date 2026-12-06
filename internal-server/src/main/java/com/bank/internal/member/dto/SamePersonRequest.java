package com.bank.internal.member.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDate;

// 같은 사람인지 묻는 요청 (서버1 → 서버2, 신분증에서 읽은 값)
public record SamePersonRequest(
        @NotBlank String name,                                         // 신분증 이름
        @NotNull LocalDate birthDate                                   // 신분증 생년월일 ("1995-01-01")
) {
}