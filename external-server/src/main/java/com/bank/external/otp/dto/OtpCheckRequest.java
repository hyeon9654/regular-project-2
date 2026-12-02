package com.bank.external.otp.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

// Otp 체크 요청
public record OtpCheckRequest(
        @NotBlank
        @Pattern(regexp = "01[016789]\\d{7,8}")  // 하이픈 없는 휴대폰 번호
        String phone,

        @NotBlank
        @Pattern(regexp = "\\d{6}")              // 숫자 6자리만
        String code
) {
}

/*
01 : 반드시 01로 시작
[016789] : 그다음 한글자는 0,1,6,7,8,9 중 하나 (010, 011 등등)
\\d : 숫자 하나
{7,8} 바로 앞(숫자) 7개 또는 8개
*/
