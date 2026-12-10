package internal.ledger.dto;

import internal.ledger.LedgerEntry;

import java.math.BigDecimal;
import java.time.LocalDateTime;

// 서버1의 사본 저장에만 사용한다. 고객에게는 기존 LedgerEntryResponse를 반환한다.
public record LedgerPosting(String requestNo, String depositReference, Entry primary, Entry recipient) {
    public record Account(Long accountId, String accountNo, Long memberId, LocalDateTime createdAt) {
    }

    public record Entry(Long entryId, String txNo, Account account, String entryType, BigDecimal amount,
                        BigDecimal balanceAfter, String counterpartyAccountNo, String memo, LocalDateTime occurredAt) {
        public Entry(LedgerEntry entry, Account account) {
            this(entry.getEntryId(), entry.getTxNo(), account, entry.getEntryType(), entry.getAmount(),
                    entry.getBalanceAfter(), entry.getCounterpartyAccountNo(), entry.getMemo(), entry.getCreatedAt());
        }
    }
}
