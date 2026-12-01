package com.bank.external.otp;

import com.bank.external.common.exception.ErrorCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

@Getter
@RequiredArgsConstructor
public enum OtpErrorCode implements ErrorCode {
    ALREADY_SIGNED_UP(HttpStatus.CONFLICT, "이미 가입된 휴대폰 번호입니다"), // 409
    RESEND_TOO_SOON(HttpStatus.TOO_MANY_REQUESTS, "30초 뒤에 다시 요청해 주세요"), // 429
    CODE_NOT_FOUND(HttpStatus.BAD_REQUEST, "인증번호를 다시 요청해 주세요"), // 400
    TOO_MANY_FAILS(HttpStatus.TOO_MANY_REQUESTS, "5번 틀렸습니다. 인증번호를 다시 요청해 주세요"), // 429
    CODE_WRONG(HttpStatus.BAD_REQUEST, "인증번호가 맞지 않습니다"); // 400


    private final HttpStatus status;
    private final String message;
}
