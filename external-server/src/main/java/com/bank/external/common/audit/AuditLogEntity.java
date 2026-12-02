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

    private Long employeeId;        // 일한 직원 번호
    private Long memberId;          // 대상 고객 번호 (누구 정보를 건드렸나)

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

    @Column(length = 36)
    private String requestId;       // 요청 번호 (request_log와 이어 보는 열쇠)

    @Column(length = 45)
    private String sourceIp;        // 보낸 IP (어디서 했나, IPv6까지 들어가는 길이)

    @Column(length = 100)
    private String methodName;      // 실행한 메서드 (예: OtpService.send)

    // 모든 값 받아 기록 만드는 생성자, 아래 두 메서드를 통해 만든다 -> private
    private AuditLogEntity(Long employeeId, Long memberId, String action, String targetType,
                           String targetKey, boolean success, String errorCode, String requestId, String sourceIp, String methodName ){
        this.employeeId = employeeId;           // 일을 한 직원 번호
        this.memberId = memberId;               // 대상 고객 번호
        this.action = action;                   // 행위 이름
        this.targetType = targetType;           // 대상 종류
        this.targetKey = targetKey;             // 대상 번호
        this.success = success;                 // 성공 여부
        this.errorCode = errorCode;             // 실패 이유
        this.requestId = requestId;             // 요청 번호
        this.sourceIp = sourceIp;               // 보낸 IP
        this.methodName = methodName;           // 실행한 메서드
    }

    // 성공 기록
    public static AuditLogEntity succeeded(Long employeeId, Long memberId, String action,
                                           String targetType, String targetKey, String requestId, String sourceIp, String methodName) {
        return new AuditLogEntity(employeeId, memberId, action, targetType, targetKey,
                true, null, // 성공이라 에러 코드는 비워 둔다
                requestId, sourceIp, methodName);
    }

    // 실패 기록
    public static AuditLogEntity failed(Long employeeId, Long memberId, String action, String targetType,
                                        String targetKey, String errorCode, String requestId, String sourceIp, String methodName){
        return new AuditLogEntity(employeeId, memberId, action, targetType, targetKey,
                false, errorCode, // 실패 에러코드
                requestId, sourceIp, methodName);
    }
}
