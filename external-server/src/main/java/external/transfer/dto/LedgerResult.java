package external.transfer.dto;

import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDateTime;

// 서버2 응답의 공개 필드만 읽는다. 수신 계좌 잔액이나 회원 정보는 포함하지 않는다.
@Getter
@Setter
public class LedgerResult {
    private String requestNo;
    private Long entryId;
    private Long accountId;
    private String entryType;
    private BigDecimal amount;
    private BigDecimal balanceAfter;
    // 원장 행이 없는 계좌의 잔액이 0원일 때만 거래번호가 비어 있을 수 있다.
    private String txNo;
    // 이체의 두 원장 행이 모두 생성되었는지 서버1이 응답을 대조할 때 사용한다.
    private String recipientTxNo;
    private LocalDateTime occurredAt;
}
