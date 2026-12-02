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

// Fink 테이블 정의서 (1) 2~3쪽 DB1 ledger의 입출금 및 조회에 사용하는 컬럼.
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

    // 원장에는 입금은 양수, 출금은 음수로 기록한다.
    @Column(name = "amount", nullable = false, precision = 18, scale = 0)
    private BigDecimal amount;

    @Column(name = "balance_after", nullable = false, precision = 18, scale = 0)
    private BigDecimal balanceAfter;

    @Column(name = "channel", nullable = false, length = 20)
    private String channel;

    @Column(name = "occurred_at", nullable = false)
    private LocalDateTime occurredAt;

    LedgerEntry(String txNo, Long accountId, String entryType, BigDecimal amount,
                BigDecimal balanceAfter, String channel) {
        this.txNo = txNo;
        this.accountId = accountId;
        this.entryType = entryType;
        this.amount = amount;
        this.balanceAfter = balanceAfter;
        this.channel = channel;
        this.occurredAt = LocalDateTime.now();
    }
}
