package com.bank.external.common.audit;

import com.bank.external.common.exception.BusinessException;
import com.bank.external.common.exception.CommonErrorCode;
import lombok.RequiredArgsConstructor;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;

import java.lang.annotation.Annotation;
import java.util.Objects;

@Aspect // 메서드에 끼어드는 일을 담은 AOP 클래스
@Component
@RequiredArgsConstructor
public class AuditAspect {

    private final AuditLogService auditLogService;

    @Around("@annotation(audit)") // @Audit 붙은 메서드를 앞뒤로 감싼다
    public Object record(ProceedingJoinPoint joinPoint, Audit audit) throws Throwable{ // joinpoint -> 감싼 원래 메소드
        Long employeeId = null;     // 일을 한 직원 (직원 토큰일 때)
        Long memberId = null;       // 관련된 고객 (고객 토큰일 때)

        Authentication login = SecurityContextHolder.getContext().getAuthentication(); // 지금 요청을 보낸 사람의 로그인 정보를 담아둔다

        if (login instanceof JwtAuthenticationToken jwtLogin){ // 로그인한 요청일때만
            Jwt jwt = jwtLogin.getToken();
            Long id = Long.valueOf(jwt.getSubject()); // sub칸 : 고객번호 또는 직원번호
            String role = jwt.getClaimAsString("role"); // role칸 : role타입

            if ("STAFF".equals(role)){  // 직원이면 직원id
                employeeId = id;
            } else if ("CUSTOMER".equals(role)) { // 고객이면 고객id
                memberId = id;
            }
        }
        String targetType = null;
        String targetKey = null;

        MethodSignature signature = (MethodSignature) joinPoint.getSignature(); // 원래 메소드 정보
        Annotation[][] paramAnnotation = signature.getMethod().getParameterAnnotations(); // 매개변수마다 붙은 어노테이션 목록
        Object[] args = joinPoint.getArgs(); // 실제 넘어온 값들

        for (int i = 0; i < args.length; i++) { // 매개변수를 하나씩 본다
            for (Annotation annotation : paramAnnotation[i]) { // 그 매개변수에 붙은 어노테이션을 하나씩 본다
                if (annotation instanceof AuditTarget target){ // @AuditTarget 이면
                     targetType = target.value();              // 대상 종류 ("계좌")
                     targetKey = Objects.toString(args[i], null); // 대상 번호, 값이 null이면 null
                }
            }
        }

        try {
            Object result = joinPoint.proceed();    // 원래 메소드 실행
            auditLogService.saveLog(AuditLogEntity.succeeded(
                    employeeId,memberId,audit.value(), targetType, targetKey // 성공 기록
            ));
            return result;
        } catch (Throwable e) {
            String errorCode = CommonErrorCode.INTERNAL_ERROR.name(); // 기본값 : 예상 못 한 에러
            if (e instanceof BusinessException business) {            // 우리가 정해 둔 업무 에러면
                errorCode = business.getErrorCode().name();           // 그 에러 코드 이름 (예: PIN_LOCKED)
            }
            auditLogService.saveLog(AuditLogEntity.failed(
                    employeeId, memberId, audit.value(), targetType, targetKey, errorCode // 실패 기록 + 이유
            ));
            throw e;
        }
    }
}
