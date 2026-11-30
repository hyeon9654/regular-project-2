package com.bank.external.transfer.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;

// 수업 MovieDto처럼 일반 클래스와 Lombok을 사용한다. record는 사용하지 않는다.
@Getter
@Setter
@NoArgsConstructor
public class TransferCreateRequest {
    // 임시 API 계약: 호출자가 같은 요청 재제출에 사용할 요청번호. 현재는 저장하지 않고 503을 반환한다.
    @NotBlank
    private String requestNo;

    @NotNull
    private Long accountId;

    @NotBlank
    private String requestType;

    @NotNull
    private BigDecimal amount;
    // 회원 ID, 받는 계좌, 상태, 결과 거래번호는 입력 항목으로 받지 않는다.
}
