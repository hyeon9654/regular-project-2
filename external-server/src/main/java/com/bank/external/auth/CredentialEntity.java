package com.bank.external.auth;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Entity
@Table(name = "credential")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class CredentialEntity {
    @Id                              // PK : 직접 값을 넣는다 (자동 번호 아님)
    private Long memberId;           // 회원 번호 : 서버2(DB2 원장)가 만들어 준 값

    @Column(nullable = false)
    private String pinHash;        // 간편비밀번호(PIN 6자리) BCrypt 해시

    @Column(nullable = false)
    private int failedCount;        // 연속으로 틀린 횟수

    private LocalDateTime locked; // 잠긴 시각

    // static 필드라 컬럼으로 만들지 않는다
    private static final int MAX_FAILED = 5;

    // 잠겼는지 확인
    public boolean isLocked(){
        return locked != null; // 잠긴 시각이 있으면 잠긴 상태
    }

    // PIN이 틀렸을때 failedCount += 1
    public void recordFailure(){
        failedCount++;
        if (failedCount >= MAX_FAILED){
            locked = LocalDateTime.now();
        }
    }

    // 가입할 때 새 간편비밀번호 줄 만들기
    public CredentialEntity(Long memberId, String pinHash) {
        this.memberId = memberId;        // 서버2가 돌려준 회원 번호
        this.pinHash = pinHash;          // 서비스가 BCrypt로 만든 PIN 해시
        this.failedCount = 0;            // 처음엔 틀린 횟수 0
    }

    // PIN이 맞았을 때 failedCount = 0으로 초기화
    public void resetFailures(){
        failedCount = 0;
    }
}
