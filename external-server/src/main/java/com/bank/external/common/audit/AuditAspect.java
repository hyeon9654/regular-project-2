package com.bank.external.common.audit;

import com.bank.external.common.exception.BusinessException;
import com.bank.external.common.exception.CommonErrorCode;
import com.bank.external.common.log.LoginPerson;
import com.bank.external.common.log.RequestInfo;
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
        LoginPerson person = LoginPerson.findNow(); // 지금 로그인한 사람
        Long employeeId = person.employeeId();      // 일한 직원 번호
        Long memberId = null;          // 대상 고객 번호, 아래에서 @AUditMember로 채우기

        String targetType = null;   // 대상 종류 칸
        String targetKey = null;    // 대상 번호 칸

        // MethodSignature: 메서드 정보를 담은 객체
        MethodSignature signature = (MethodSignature) joinPoint.getSignature(); // 원래 메소드 정보
        String requestId = RequestInfo.getRequestId();  // 요청 번호
        String sourceIp = RequestInfo.getSourceIp();    // 보낸 IP
        String methodName = signature.getDeclaringType().getSimpleName()+ "." + signature.getName(); // 클래스 이름
        Annotation[][] paramAnnotation = signature.getMethod().getParameterAnnotations(); // 매개변수마다 붙은 어노테이션 목록
        Object[] args = joinPoint.getArgs(); // 실제 넘어온 값들

        for (int i = 0; i < args.length; i++) { // 매개변수를 하나씩 본다
            for (Annotation annotation : paramAnnotation[i]) { // 그 매개변수에 붙은 어노테이션을 하나씩 본다
                if (annotation instanceof AuditTarget target && targetType == null){ // @AuditTarget이고 아직 안 채웠으면 (첫 값만)
                     targetType = target.value();                           // 대상 종류 ("계좌")
                     targetKey = Objects.toString(args[i], null); // 대상 번호, 값이 null이면 null
                }
                if (annotation instanceof AuditMember && memberId == null   // @AuditMember이고 아직 안 채웠으면
                        && args[i] instanceof Long id)                      // 값이 Long(고객 번호)일 때만
                    memberId = id;
            }
        }

        try {
            Object result = joinPoint.proceed();    // 원래 메소드 실행
            auditLogService.saveLog(AuditLogEntity.succeeded(
                    employeeId,memberId,audit.value(), targetType, targetKey // 누가 누구것을 무엇을
                    ,requestId, sourceIp, methodName                         // 요청 번호 , ip, 메서드
            ));
            return result;
        } catch (Throwable e) {
            String errorCode = CommonErrorCode.INTERNAL_ERROR.name(); // 기본값 : 예상 못 한 에러
            if (e instanceof BusinessException business) {            // 우리가 정해 둔 업무 에러면
                errorCode = business.getErrorCode().name();           // 그 에러 코드 이름 (예: PIN_LOCKED)
            }
            auditLogService.saveLog(AuditLogEntity.failed(
                    employeeId, memberId, audit.value(), targetType, targetKey, errorCode // 실패 기록 + 이유
                    ,  requestId, sourceIp, methodName
            ));
            throw e;
        }
    }
}
