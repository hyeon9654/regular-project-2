package external.transfer.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

// DB1에 저장된 마지막 사본이다. DB2의 현재 잔액이나 출금 가능 금액을 보장하지 않는다.
public record BalanceCopyResponse(Long accountId, Long entryId, BigDecimal balanceAfter,
                                  String txNo, LocalDateTime occurredAt, LocalDateTime copiedAt,
                                  String source) {
}
