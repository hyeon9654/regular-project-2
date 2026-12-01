package com.bank.external.otp.dto;

import java.time.LocalDateTime;

// 발송 응답
public record OtpSendResponse(
        LocalDateTime expiresAt // 인증번호 끝나는 시각
) {
}
