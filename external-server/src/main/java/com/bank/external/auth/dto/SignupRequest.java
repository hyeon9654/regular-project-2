package com.bank.external.auth.dto;

import jakarta.validation.constraints.*;
import java.time.LocalDate;

// 회원가입 요청 (앱 → 서버1)
public record SignupRequest(
        @NotBlank
        @Size(max = 50)
        String name,                              // 이름

        @NotNull
        @Past                                     // 오늘보다 앞선 날짜만
        LocalDate birthDate,                      // 생년월일 ("1990-05-14" 모양으로 받음)

        @NotBlank
        @Pattern(regexp = "01[016789]\\d{7,8}")   // 문자 인증 때와 같은 휴대폰 번호 모양
        String phone,                             // 연락처 (문자 인증한 번호)

        @Email                                    // 이메일 모양인지 (비어 있으면 통과)
        @Size(max = 100)
        String email,                             // 이메일 (안 내도 됨)

        @NotBlank
        @Size(max = 200)
        String address,                           // 주소

        @NotBlank
        @Pattern(regexp = "\\d{6}")               // 숫자 6자리
        String pin,                               // 간편비밀번호

        @NotBlank
        @Size(max = 100)
        String deviceUuid                         // 앱이 만든 기기 UUID
) {
}