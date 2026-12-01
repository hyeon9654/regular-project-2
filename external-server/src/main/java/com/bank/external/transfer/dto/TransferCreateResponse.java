package com.bank.external.transfer.dto;

import com.bank.external.transfer.TransferEntity;
import lombok.Getter;

import java.time.LocalDateTime;

// 향후 요청 접수용 응답 후보. 현재 생성 API는 항상 503이며 이 DTO를 성공 응답으로 반환하지 않는다.
// 접수 응답에는 원장 잔액이나 거래 성공 여부를 넣지 않는다.
@Getter
public class TransferCreateResponse {
    private final String requestNo;
    private final String status;
    private final LocalDateTime createdAt;

    public TransferCreateResponse(TransferEntity entity) {
        this.requestNo = entity.getRequestNo();
        this.status = entity.getStatus();
        this.createdAt = entity.getCreatedAt();
    }
}
