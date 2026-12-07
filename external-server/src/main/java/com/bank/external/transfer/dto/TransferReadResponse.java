package com.bank.external.transfer.dto;

import com.bank.external.transfer.TransferEntity;
import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Getter;

import java.math.BigDecimal;
import java.time.LocalDateTime;

// 단건 조회에서는 이 객체 한 개를, 목록 조회에서는 이 객체의 리스트를 JSON으로 반환한다.
@Getter
public class TransferReadResponse {
    private final Long requestId;
    private final String requestNo;
    private final Long accountId;
    private final String requestType;
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private final String toAccountNo;
    private final BigDecimal amount;
    private final String status;
    // DB1에 저장된 값만 반환한다. 실시간 원장 조회 결과나 잔액을 뜻하지 않는다.
    private final String resultTxNo;
    private final LocalDateTime createdAt;
    // 처리중에는 null이다. DB2 원장 거래의 occurredAt과 별개의 시각이다.
    private final LocalDateTime processedAt;

    // 조회한 행에서 API에 공개할 필드만 복사한다. resultTxNo가 비어 있으면 그대로 전달한다.
    public TransferReadResponse(TransferEntity entity) {
        this.requestId = entity.getRequestId();
        this.requestNo = entity.getRequestNo();
        this.accountId = entity.getAccountId();
        this.requestType = entity.getRequestType();
        if (TransferEntity.TRANSFER.equals(entity.getRequestType())) {
            this.toAccountNo = entity.getToAccountNo();
        } else {
            this.toAccountNo = null;
        }
        this.amount = entity.getAmount();
        this.status = entity.getStatus();
        this.resultTxNo = entity.getResultTxNo();
        this.createdAt = entity.getCreatedAt();
        this.processedAt = entity.getProcessedAt();
    }
}
