package com.bank.internal.member;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.time.LocalDateTime;

// DB2 원장 회원 (가입 후 안 바뀌는 값만)
@Entity
@Table(name = "member")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class MemberEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long memberId;                               // 회원 번호 (서버1 DB1에도 이 값이 저장됨)

    @Column(nullable = false, unique = true, length = 20)
    private String memberNo;                             // 회원 코드 (예: M-20261010-1234)

    @Column(nullable = false, length = 50)
    private String name;                                 // 이름

    @Column(nullable = false)
    private LocalDate birthDate;                         // 생년월일

    @Column(nullable = false)
    private LocalDateTime createdAt;                     // 가입 일시
}
