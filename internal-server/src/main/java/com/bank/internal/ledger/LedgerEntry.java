package com.bank.internal.ledger;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;

// DB1 init.sql의 ledger 매핑. 모든 거래의 저장 금액은 양수다.
@Entity
@Table(name = "ledger")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class LedgerEntry {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "entry_id")
    private Long entryId;

    @Column(name = "tx_no", nullable = false, unique = true, length = 30)
    private String txNo;

    @Column(name = "account_id", nullable = false)
    private Long accountId;

    @Column(name = "entry_type", nullable = false, length = 20)
    private String entryType;

    @Column(name = "amount", nullable = false, precision = 18, scale = 0)
    private BigDecimal amount;

    @Column(name = "balance_after", nullable = false, precision = 18, scale = 0)
    private BigDecimal balanceAfter;

    @Column(name = "counterparty_account_no", length = 20)
    private String counterpartyAccountNo;

    @Column(name = "memo", length = 50)
    private String memo;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    LedgerEntry(String txNo, Long accountId, String entryType, BigDecimal amount,
                BigDecimal balanceAfter, String counterpartyAccountNo) {
        this.txNo = txNo;
        this.accountId = accountId;
        this.entryType = entryType;
        this.amount = amount;
        this.balanceAfter = balanceAfter;
        this.counterpartyAccountNo = counterpartyAccountNo;
        this.createdAt = LocalDateTime.now();
    }
}
