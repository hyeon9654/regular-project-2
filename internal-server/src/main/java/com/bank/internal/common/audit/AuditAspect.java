package com.bank.internal.common.audit;

import lombok.RequiredArgsConstructor;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.stereotype.Component;

@Aspect // 메서드에 끼어드는 일을 담은 AOP 클래스
@Component
@RequiredArgsConstructor
public class AuditAspect {

    private final AuditLogService auditLogService;

    @Around("@annotation(audit)") // @Audit 붙은 메서드를 앞뒤로 감싼다
    public Object record(ProceedingJoinPoint joinPoint, Audit audit) throws Throwable{ // joinpoint -> 감싼 원래 메소드

        Long employeeId = null;     // 서버1 전달 방식 정해지면 채움
        Long memberId = null;       // 서버1 전달 방식 정해지면 채움
        String targetType = null;
        String targetKey = null;

        try {
            Object result = joinPoint.proceed();    // 원래 메소드 실행
            auditLogService.saveLog(AuditLogEntity.succeeded(
                    employeeId,memberId,audit.value(), targetType, targetKey // 성공 기록
            ));
            return result;
        } catch (Throwable e){
            auditLogService.saveLog(AuditLogEntity.failed(
                    employeeId,memberId, audit.value(), targetType, targetKey, null
            ));
            throw e;
        }
    }
}
