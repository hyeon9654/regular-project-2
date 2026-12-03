package com.bank.internal.member;

import lombok.Getter;

// 회원 등록 중 에러를 던질 때 쓰는 예외
@Getter
class MemberException extends RuntimeException {
    private final MemberErrorCode errorCode;

    MemberException(MemberErrorCode errorCode) {
        super(errorCode.getMessage());
        this.errorCode = errorCode;
    }
}