package external.transfer.dto;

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
    // 일시적인 인증 입력. 응답·일반 DTO 직렬화에서는 제외한다.
    @com.fasterxml.jackson.annotation.JsonProperty(access = com.fasterxml.jackson.annotation.JsonProperty.Access.WRITE_ONLY)
    private String accountPassword;
    // 임시 API 계약에서 요청번호는 호출자가 재제출할 때 같은 값을 보낼 수 있도록 받는다.
    @NotBlank
    private String requestNo;

    @NotNull
    private Long accountId;

    @NotBlank
    private String requestType;

    @NotNull
    private BigDecimal amount;

    // 이체에만 받는 Fink 계좌번호를 사용한다. 회원 ID는 기존 인증 객체에서 읽는다.
    private String toAccountNo;
    // 은행 지정이 포함된 이체 요청을 명시적으로 거절하기 위해 읽는다.
    private String toBank;
    // 승인 원본을 찾는 참조값이다. 이 값의 존재만으로 입금이 승인되지는 않는다.
    private String depositReference;
}
