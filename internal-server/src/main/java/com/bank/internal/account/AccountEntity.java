package com.bank.internal.account;

import com.bank.internal.common.entity.BaseTime;
import com.bank.internal.member.MemberEntity;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

// DB2 원장 계좌 (한 번 만들면 바꾸지 않는다, setter 없음)
@Entity
@Table(name = "account")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AccountEntity extends BaseTime {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long accountId;                                // 계좌 ID

    @Column(nullable = false, unique = true, length = 20)
    private String accountNo;                              // 계좌번호 (예 110-123-456789)

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "member_id", nullable = false)      // FK 컬럼 이름
    private MemberEntity member;                           // 계좌 주인

    @Column(nullable = false)
    private String passwordHash;
}
