package com.bank.external.common.exception;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

@Getter
@RequiredArgsConstructor
public enum CommonErrorCode implements ErrorCode{ // 기능과 상관없는 공통 실패 목록
    INVALID_INPUT(HttpStatus.BAD_REQUEST, "잘못된 입력입니다"),             // 400: @Valid 검사 실패
    NOT_FOUND(HttpStatus.NOT_FOUND, "요청한 주소를 찾을 수 없습니다"),        // 404: 없는 주소
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "서버 오류입니다"),    // 500: 예상 못 한 에러 (버그)
    UNAUTHORIZED(HttpStatus.UNAUTHORIZED, "로그인이 필요합니다"),            // 401: 토큰이 없거나 잘못됨
    FORBIDDEN(HttpStatus.FORBIDDEN, "접근 권한이 없습니다"),                // 403: 로그인은 했지만 권한이 없음
    FILE_TOO_BIG(HttpStatus.CONTENT_TOO_LARGE, "파일이 너무 큽니다");       // 413: 올린 파일이 크기 제한(5MB)을 넘음

    private final HttpStatus status;
    private final String message;
}
