package com.bank.external.sms;

import com.bank.external.common.exception.ErrorCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

@Getter
@RequiredArgsConstructor
public enum SmsErrorCode implements ErrorCode {
    SEND_FAILED(HttpStatus.BAD_GATEWAY, "문자를 보내지 못했습니다. 잠시 후 다시 시도해 주세요"); // 502 : 솔라피 문제임

    private final HttpStatus status;
    private final String message;
}
