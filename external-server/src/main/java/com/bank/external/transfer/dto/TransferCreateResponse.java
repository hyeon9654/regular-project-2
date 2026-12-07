package com.bank.external.transfer.dto;

import com.bank.external.transfer.TransferEntity;
import lombok.Getter;

import java.time.LocalDateTime;

// 접수 이력을 확인할 때 필요한 요청번호, 처리 상태, 확정된 결과 거래번호와 접수 시각을 담는다.
@Getter
public class TransferCreateResponse {
    private final String requestNo;
    private final String status;
    private final String resultTxNo;
    private final LocalDateTime createdAt;
    // DB1에서 거래 결과를 확정한 시각이다.
    private final LocalDateTime processedAt;

    public TransferCreateResponse(String requestNo, String resultTxNo, LocalDateTime createdAt,
                                  LocalDateTime processedAt) {
        this.requestNo = requestNo;
        this.resultTxNo = resultTxNo;
        this.createdAt = createdAt;
        this.processedAt = processedAt;
        this.status = "완료";
    }

    // 생성 시각과 상태는 DTO에서 새로 정하지 않고 전달받은 요청 객체의 값을 복사한다.
    public TransferCreateResponse(TransferEntity entity) {
        this.requestNo = entity.getRequestNo();
        this.resultTxNo = entity.getResultTxNo();
        this.status = entity.getStatus();
        this.createdAt = entity.getCreatedAt();
        this.processedAt = entity.getProcessedAt();
    }
}
