package com.bank.external.common.exception;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

// 서버2(원장)를 부를 때 나는 에러
@Getter
@RequiredArgsConstructor
public enum InternalErrorCode implements ErrorCode {
    LEDGER_DOWN(HttpStatus.SERVICE_UNAVAILABLE, "잠시 후 다시 시도해 주세요"),      // 503 서버2에 연결이 안 됨
    LEDGER_BAD_ANSWER(HttpStatus.BAD_GATEWAY, "처리 중 문제가 생겼습니다");         // 502 서버2가 예상 못 한 답을 줌

    private final HttpStatus status;
    private final String message;
}