package com.bank.internal.member;

import com.bank.internal.common.entity.BaseTime;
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
public class MemberEntity extends BaseTime {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long memberId;                               // 회원 번호 (서버1 DB1에도 이 값이 저장됨)

    @Column(nullable = false, unique = true, length = 20)
    private String memberNo;                             // 회원 코드 (예: M-20261010-1234)

    @Column(nullable = false, length = 50)
    private String name;                                 // 이름

    @Column(nullable = false)
    private LocalDate birthDate;                         // 생년월일

    // 가입할 때 새 회원 줄 만들기
    MemberEntity(String memberNo, String name, LocalDate birthDate) {
        this.memberNo = memberNo;
        this.name = name;
        this.birthDate = birthDate;
    }

    // 같은 사람인지 (이름과 생년월일이 둘 다 같으면 true) -> 같은 가입을 두 번 보내도 회원이 두 명 생기거나 고객이 막히지 않게
    public boolean isSamePerson(String name, LocalDate birthDate) {
        return this.name.equals(name)                // 이름 비교
                && this.birthDate.equals(birthDate); // 생년월일 비교
    }
}
