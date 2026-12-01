package com.bank.external.otp.dto;

import java.time.LocalDateTime;

public record OtpSendResponse(
        LocalDateTime expiresAt // 인증번호 끝나는 시각
) {
}
