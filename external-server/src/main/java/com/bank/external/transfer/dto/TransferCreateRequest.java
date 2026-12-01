package com.bank.external.transfer.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;

// 수업 MovieDto처럼 일반 클래스와 Lombok을 사용한다. record는 사용하지 않는다.
// Controller의 @Valid는 @NotBlank로 빈 문자열·공백을, @NotNull로 빠진 값을 검사한다.
// 계좌 ID가 양수인지, 금액이 정수 범위에 있는지 같은 세부 규칙은 Service가 Entity의 검증 메서드로 확인한다.
@Getter
@Setter
@NoArgsConstructor
public class TransferCreateRequest {
    // 임시 API 계약에서 요청번호는 호출자가 재제출할 때 같은 값을 보낼 수 있도록 받는다.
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
