package com.bank.external.account;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

// DB1 계좌 사본 (DB2 원장 account를 그대로 옮긴 것, 화면 표시용)
@Entity
@Table(name = "account")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AccountEntity {

    @Id
    private Long accountId;                         // 계좌 ID : 서버2(DB2 원장)가 만든 값 그대로

    @Column(nullable = false, unique = true, length = 20)
    private String accountNo;                       // 계좌번호

    @Column(nullable = false)
    private Long memberId;                          // 회원 번호 : DB2 값 (DB1에는 member 테이블이 없어서 숫자로만)

    @Column(nullable = false)
    private LocalDateTime createdAt;                // 개설 일시 : 원장 값을 그대로 옮김 (사본 넣은 시각 아님)
}
