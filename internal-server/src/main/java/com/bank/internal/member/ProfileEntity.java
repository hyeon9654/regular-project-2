package com.bank.internal.member;

import com.bank.internal.common.entity.BaseTime;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

// DB2 원장 회원 정보 이력 (바뀌면 새 줄을 쌓는다)
@Entity
@Table(name = "profile",
        uniqueConstraints = @UniqueConstraint(columnNames = {"member_id", "version"})) // 한 회원에 같은 판 번호는 1줄만, ex)1,1 랑 1,1 같이있으면 X
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ProfileEntity extends BaseTime {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long profileId;                      // 이력 번호

    @ManyToOne(fetch = FetchType.LAZY)           // 회원 1명 : profile 여러 줄
    @JoinColumn(name = "member_id", nullable = false) // FK 컬럼 이름
    private MemberEntity member;                 // 이 정보의 주인

    @Column(nullable = false)
    private int version;                         // 판 번호 (가입 때 1, 바뀔 때마다 +1)

    @Column(nullable = false, length = 20)
    private String phone;                        // 연락처

    @Column(length = 100)
    private String email;                        // 이메일 (선택)

    @Column(nullable = false, length = 200)
    private String address;                      // 주소

    @Column(nullable = false)
    private boolean withdrawn;                   // 탈퇴 여부 (true면 탈퇴한 줄)


}