package com.bank.external.otp.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

// 발송 요청
public record OtpSendRequest(
        @NotBlank
        @Pattern(regexp = "01[016789]\\d{7,8}") // 하이픈 없는 휴대폰 번호 ex)01053612212
        String phone
) {
}
