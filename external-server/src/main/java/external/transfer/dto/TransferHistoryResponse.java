package external.transfer.dto;

import lombok.AllArgsConstructor;
import lombok.Getter;

import java.math.BigDecimal;
import java.time.LocalDateTime;

// 고객 앱의 목록과 상세가 함께 쓰는 읽기 응답이다.
@Getter
@AllArgsConstructor
public class TransferHistoryResponse {
    private final Long entryId;
    private final Long requestId;
    private final String accountNo;
    private final String type;
    private final String name;
    private final String otherNo;
    private final String fromAccountNo;
    private final String toAccountNo;
    private final BigDecimal amount;
    private final BigDecimal after;
    private final String status;
    private final String txNo;
    private final String requestNo;
    private final LocalDateTime at;
    private final LocalDateTime processedAt;
    private final String reason;
}
