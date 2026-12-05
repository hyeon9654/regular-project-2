package com.bank.internal.account;

import com.bank.internal.common.exception.ErrorCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

// 계좌 개설 때 나는 에러
@Getter
@RequiredArgsConstructor
enum AccountErrorCode implements ErrorCode {
    MEMBER_NOT_FOUND(HttpStatus.NOT_FOUND, "회원을 찾을 수 없습니다"),        // 404 없는 회원 번호
    TRY_AGAIN(HttpStatus.SERVICE_UNAVAILABLE, "잠시 후 다시 시도하세요");      // 503 계좌번호가 계속 겹침

    private final HttpStatus status;
    private final String message;
}
