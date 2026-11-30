package com.bank.external.otp;

import com.bank.external.common.entity.BaseTime;
import com.bank.external.member.MemberEntity;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Entity
@Table(name = "otp")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class OtpEntity extends BaseTime {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long otpId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "member_id")
    private MemberEntity member;

    @Enumerated(EnumType.STRING)    // enum을 이름(SIGNUP)으로 저장
    @Column(nullable = false, length = 20)
    private OtpPurpose purpose;     // 용도

    @Enumerated(EnumType.STRING)    // enum을 이름(SMS)으로 저장
    @Column(nullable = false, length = 10)
    private OtpChannel channel;     // 보내는 방법

    @Column(nullable = false, length = 100)
    private String destination;     // 보낸 곳 (휴대폰 번호)

    @Column(nullable = false)
    private String codeHash;        // 인증번호 BCrypt 해시

    @Column(nullable = false)
    private int attemptCount;       // 틀린 횟수

    @Column(nullable = false)
    private LocalDateTime expiresAt;// 만료 시각

    private LocalDateTime verifiedAt; // 인증 완료 시각, null이면 아직 인증 안 됨

    // 회원가입 문자 인증 기록 만들기
    public static OtpEntity createForSignup(String phone, String codeHash, LocalDateTime expiresAt){
        OtpEntity otp = new OtpEntity();
        otp.purpose = OtpPurpose.SIGNUP;
        otp.channel = OtpChannel.SMS;
        otp.destination = phone;
        otp.codeHash = codeHash;
        otp.expiresAt = expiresAt;
        otp.attemptCount = 0;       // 틀린 횟수는 0부터
        return otp;                 // member, verifiedAt은 비워 둠 (가입전, 인증전)
    }
}
