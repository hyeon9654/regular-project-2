package com.bank.internal.ledger;

import lombok.Getter;

// RuntimeException이 트랜잭션 밖으로 전달되면 Spring이 그 요청의 변경을 롤백한다.
@Getter
class LedgerException extends RuntimeException {
    private final LedgerErrorCode errorCode;

    LedgerException(LedgerErrorCode errorCode) {
        super(errorCode.getMessage());
        this.errorCode = errorCode;
    }
}
