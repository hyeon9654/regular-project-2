package internal.ledger.dto;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;

// 서버1의 JSON 본문을 받는다. 회원 번호는 별도의 인증 경로에서 검증한다.
@Getter
@Setter
@NoArgsConstructor
public class LedgerTransferRequest {
    @com.fasterxml.jackson.annotation.JsonProperty(access = com.fasterxml.jackson.annotation.JsonProperty.Access.WRITE_ONLY)
    private String accountPassword;
    private String requestNo;
    private Long accountId;
    private String requestType;
    private BigDecimal amount;
    // 입금에 필요한 승인 원본 참조번호. 회원 ID와 원장 채널은 요청 본문에서 받지 않는다.
    private String depositReference;
    // 계좌 간 이체에서만 사용하는 받는 Fink 계좌번호.
    private String toAccountNo;
    private String toBank;
}
