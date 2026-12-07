package com.bank.internal.member.dto;

import jakarta.validation.constraints.*;
import java.time.LocalDate;

// 회원 추가 요청 (서버1 → 서버2)
public record MemberAddRequest(
        @NotBlank
        @Size(max = 50)
        String name,                              // 이름

        @NotNull
        @Past                                     // 오늘보다 앞선 날짜만
        LocalDate birthDate,                      // 생년월일

        @NotBlank
        @Pattern(regexp = "01[016789]\\d{7,8}")   // 휴대폰 번호 모양 (숫자만)
        String phone,                             // 연락처

        @Email                                    // 이메일 모양인지 (비어 있으면 통과)
        @Size(max = 100)
        String email,                             // 이메일 (선택)

        @NotBlank
        @Size(max = 200)
        String address                            // 주소
) {
}
