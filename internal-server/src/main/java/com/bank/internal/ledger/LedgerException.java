package com.bank.internal.ledger;

import lombok.Getter;

@Getter
class LedgerException extends RuntimeException {
    private final LedgerErrorCode errorCode;

    LedgerException(LedgerErrorCode errorCode) {
        super(errorCode.getMessage());
        this.errorCode = errorCode;
    }
}
