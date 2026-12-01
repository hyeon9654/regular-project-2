package com.bank.internal.ledger.dto;

import com.bank.internal.ledger.LedgerEntry;
import lombok.Getter;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Getter
public class LedgerEntryResponse {
    private final String requestNo;
    private final Long entryId;
    private final String txNo;
    private final Long accountId;
    private final String entryType;
    private final BigDecimal amount;
    private final BigDecimal balanceAfter;
    private final String channel;
    private final LocalDateTime occurredAt;

    public LedgerEntryResponse(String requestNo, LedgerEntry entry) {
        this.requestNo = requestNo;
        this.entryId = entry.getEntryId();
        this.txNo = entry.getTxNo();
        this.accountId = entry.getAccountId();
        this.entryType = entry.getEntryType();
        this.amount = entry.getAmount();
        this.balanceAfter = entry.getBalanceAfter();
        this.channel = entry.getChannel();
        this.occurredAt = entry.getOccurredAt();
    }
}
