package com.bank.internal.member;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

// 회원 등록 때 나는 에러
@Getter
@RequiredArgsConstructor
enum MemberErrorCode {
    INVALID_INPUT(HttpStatus.BAD_REQUEST, "회원 정보를 확인하세요"),               // 400 값이 비었거나 모양이 틀림
    PHONE_TAKEN(HttpStatus.CONFLICT, "다른 회원이 쓰고 있는 연락처입니다"),         // 409 이 번호의 주인이 다른 사람
    TRY_AGAIN(HttpStatus.SERVICE_UNAVAILABLE, "잠시 후 다시 시도하세요");           // 503 회원 코드가 계속 겹침

    private final HttpStatus status;
    private final String message;
}