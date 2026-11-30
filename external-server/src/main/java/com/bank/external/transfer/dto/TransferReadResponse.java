package com.bank.external.transfer.dto;

import com.bank.external.transfer.TransferEntity;
import lombok.Getter;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Getter
public class TransferReadResponse {
    private final Long requestId;
    private final String requestNo;
    private final Long accountId;
    private final String requestType;
    private final BigDecimal amount;
    private final String status;
    // DB2에 저장된 값만 반환한다. 실시간 원장 조회 결과나 잔액을 뜻하지 않는다.
    private final String resultTxNo;
    private final LocalDateTime createdAt;

    public TransferReadResponse(TransferEntity entity) {
        this.requestId = entity.getRequestId();
        this.requestNo = entity.getRequestNo();
        this.accountId = entity.getAccountId();
        this.requestType = entity.getRequestType();
        this.amount = entity.getAmount();
        this.status = entity.getStatus();
        this.resultTxNo = entity.getResultTxNo();
        this.createdAt = entity.getCreatedAt();
    }
}
