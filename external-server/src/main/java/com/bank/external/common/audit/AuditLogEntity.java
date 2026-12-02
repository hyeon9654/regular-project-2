package com.bank.external.common.audit;

import com.bank.external.common.entity.BaseTime;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "audit")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AuditLogEntity extends BaseTime { // created_at(기록 시각)은 BaseTime이 저장할 때 자동으로 채운다
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long logId;

    private Long employeeId;
    private Long memberId;

    @Column(nullable = false, length = 30)
    private String action;          // 행위 이름 (@Audit의 값)

    @Column(length = 20)
    private String targetType;      // 대상 종류 ("계좌", "원장")

    @Column(length = 30)
    private String targetKey;       // 대상 번호 (계좌번호, 회원 코드)

    @Column(nullable = false)
    private boolean success;        // 성공하면 true, 실패하면 false

    @Column(length = 50)
    private String errorCode;       // 실패 이유 (에러 코드)

    // 모든 값 받아 기록 만드는 생성자, 아래 두 메서드를 통해 만든다 -> private
    private AuditLogEntity(Long employeeId, Long memberId, String action, String targetType, String targetKey, boolean success, String errorCode ){
        this.employeeId = employeeId;           // 일을 한 직원 번호
        this.memberId = memberId;               // 일을 한 고객 번호
        this.action = action;                   // 행위 이름
        this.targetType = targetType;           // 대상 종류
        this.targetKey = targetKey;             // 대상 번호
        this.success = success;                 // 성공 여부
        this.errorCode = errorCode;             // 실패 이유
    }

    // 성공 기록
    public static AuditLogEntity succeeded(Long employeeId, Long memberId, String action, String targetType, String targetKey) {
        return new AuditLogEntity(employeeId, memberId, action, targetType, targetKey,
                true, null);                    // 성공이라 에러 코드는 비워 둔다
    }

    // 실패 기록
    public static AuditLogEntity failed(Long employeeId, Long memberId, String action, String targetType, String targetKey, String errorCode){
        return new AuditLogEntity(employeeId, memberId, action, targetType, targetKey,
                false, errorCode); // 실패 에러코드
    }
}
