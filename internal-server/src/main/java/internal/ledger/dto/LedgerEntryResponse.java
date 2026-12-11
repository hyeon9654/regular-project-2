package internal.ledger.dto;

import internal.ledger.LedgerEntry;
import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Getter;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Getter
public class LedgerEntryResponse {
    private final String requestNo;
    private final Long entryId;
    private final String txNo;
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private final String recipientTxNo;
    private final Long accountId;
    private final String entryType;
    private final BigDecimal amount;
    private final BigDecimal balanceAfter;
    private final String channel;
    private final LocalDateTime occurredAt;

    // 원장 행이 없는 계좌의 잔액 조회 응답이다.
    public LedgerEntryResponse(Long accountId) {
        this.requestNo = null;
        this.entryId = null;
        this.txNo = null;
        this.recipientTxNo = null;
        this.accountId = accountId;
        this.entryType = null;
        this.amount = null;
        this.balanceAfter = BigDecimal.ZERO;
        this.channel = null;
        this.occurredAt = null;
    }

    public LedgerEntryResponse(String requestNo, LedgerEntry entry) {
        this(requestNo, entry, null);
    }

    public LedgerEntryResponse(String requestNo, LedgerEntry entry, String recipientTxNo) {
        this.requestNo = requestNo;
        this.entryId = entry.getEntryId();
        this.txNo = entry.getTxNo();
        this.recipientTxNo = recipientTxNo;
        this.accountId = entry.getAccountId();
        this.entryType = entry.getEntryType();
        // DB2에는 양수를 저장하고, 고객이 보는 출금 응답에서만 부호를 바꾼다.
        if ("출금".equals(entryType) || "이체출금".equals(entryType)) {
            this.amount = entry.getAmount().negate();
        } else {
            this.amount = entry.getAmount();
        }
        this.balanceAfter = entry.getBalanceAfter();
        this.channel = null;
        this.occurredAt = entry.getCreatedAt();
    }
}
