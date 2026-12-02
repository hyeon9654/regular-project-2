package com.bank.external.transfer.dto;

import com.bank.external.transfer.TransferEntity;
import lombok.Getter;

import java.time.LocalDateTime;

// 향후 접수 응답에 사용할 후보 DTO다. 현재 유효한 생성 요청은 원장 연동 전까지 503을 반환한다.
// 접수 이력을 확인할 때 필요한 요청번호, 접수 상태, 생성 시각만 담는다.
@Getter
public class TransferCreateResponse {
    private final String requestNo;
    private final String status;
    private final LocalDateTime createdAt;

    // 생성 시각과 상태는 DTO에서 새로 정하지 않고 전달받은 요청 객체의 값을 복사한다.
    public TransferCreateResponse(TransferEntity entity) {
        this.requestNo = entity.getRequestNo();
        this.status = entity.getStatus();
        this.createdAt = entity.getCreatedAt();
    }
}
