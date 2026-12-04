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

// DB2 init.sql의 ledger 매핑. 모든 거래의 저장 금액은 양수다.
// @Entity와 @Table은 이 클래스의 필드를 DB2 ledger 행에 매핑한다.
@Entity
@Table(name = "ledger")
// @Getter로 값을 읽고, JPA는 protected 기본 생성자로 저장된 행을 복원한다.
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class LedgerEntry {
    // @Id는 원장 행의 기본 키다. IDENTITY 방식으로 DB가 발급하며 내역 페이지의 기준이 된다.
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "entry_id")
    private Long entryId;

    // 거래번호는 중복을 허용하지 않는다. 이체는 출금과 입금에 각각 번호가 생긴다.
    @Column(name = "tx_no", nullable = false, unique = true, length = 30)
    private String txNo;

    // 이 원장 행이 속하는 DB2 계좌 식별자다.
    @Column(name = "account_id", nullable = false)
    private Long accountId;

    // 입금·출금·이체출금·이체입금을 구분한다.
    @Column(name = "entry_type", nullable = false, length = 20)
    private String entryType;

    // 거래 금액은 양의 정수다. precision=18, scale=0은 소수점 없는 18자리다.
    @Column(name = "amount", nullable = false, precision = 18, scale = 0)
    private BigDecimal amount;

    // 서버2가 계산한 이 거래 직후의 계좌 잔액이다.
    @Column(name = "balance_after", nullable = false, precision = 18, scale = 0)
    private BigDecimal balanceAfter;

    // 이체 시점의 상대 계좌번호다. 단순 입금·출금이면 비워 둔다.
    @Column(name = "counterparty_account_no", length = 20)
    private String counterpartyAccountNo;

    // 기존 원장 메모를 읽는 선택 컬럼이다.
    @Column(name = "memo", length = 50)
    private String memo;

    // 원장 행의 생성 시각이다. @Column의 nullable=false는 필수 열을 뜻한다.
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
