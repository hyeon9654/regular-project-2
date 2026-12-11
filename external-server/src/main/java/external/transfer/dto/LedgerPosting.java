package external.transfer.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

// 서버2에서 커밋된 결과를 읽는 내부 응답. 고객 응답 DTO와 공유하지 않는다.
public record LedgerPosting(String requestNo, String depositReference, Entry primary, Entry recipient) {
    public record Account(Long accountId, String accountNo, Long memberId, LocalDateTime createdAt) {
    }

    public record Entry(Long entryId, String txNo, Account account, String entryType, BigDecimal amount,
                        BigDecimal balanceAfter, String counterpartyAccountNo, String memo, LocalDateTime occurredAt) {
    }
}
