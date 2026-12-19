package external.common.audit;

import external.common.exception.BusinessException;
import external.common.exception.CommonErrorCode;
import external.common.log.LoginPerson;
import external.common.log.RequestInfo;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.core.annotation.Order;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;

import java.lang.annotation.Annotation;
import java.util.Objects;

@Aspect // 메서드에 끼어드는 일을 담은 AOP 클래스
@Order(1)   // 여러 AOP 순서 정할때. 숫자 작을수록 바깥에서 감싼다 -> 거래(@트랜잭셔널) 보다 바깥 , @트랜잭셔널도 일종의 AOP
@Component
@RequiredArgsConstructor
@Slf4j
public class AuditAspect {

    private final AuditLogService auditLogService;
    private static final int KEY_MAX = 30;  // target_key 칸 길이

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
                     targetKey = cut(Objects.toString(args[i], null)); // 대상 번호 (30자까지), 값이 null이면 null
                }
                if (annotation instanceof AuditMember && memberId == null   // @AuditMember이고 아직 안 채웠으면
                        && args[i] instanceof Long id)                      // 값이 Long(고객 번호)일 때만
                    memberId = id;
            }
        }

        Object result;
        try {
            result = joinPoint.proceed();  // 원래 메서드 실행
        } catch (Throwable e) {
            String errorCode = CommonErrorCode.INTERNAL_ERROR.name();   // 기본값 : 예상 못 한 에러
            if (e instanceof BusinessException businessException){      // 우리가 정한 에러면
                errorCode = businessException.getErrorCode().name();    // 그 에러 코드 이름
            }
            save(AuditLogEntity.failed(
                    // 실패 기록 + 이유 + 요청 번호 + IP + 메서드
                    employeeId, memberId, audit.value(), targetType, targetKey, errorCode, requestId, sourceIp, methodName
            ));
            throw e;
        }

        save(AuditLogEntity.succeeded( // 요까지 오면 메서드 성공
                // 누가 누구것을 무엇을 + 요청번호, IP, 메서드
                employeeId,memberId, audit.value(), targetType, targetKey, requestId, sourceIp, methodName
        ));

        return result;
    }

    // 감사로그 저장 (실패해도 하던 일은 그대로 끝낸다)
    private void save(AuditLogEntity auditLog) {
        try {
            auditLogService.saveLog(auditLog);          // DB audit 테이블에 저장
        } catch (Exception e) {                         // DB가 잠깐 안 되는 등 저장 실패
            log.error("감사로그 저장 실패 action={} targetKey={} success={}",   // 무엇을 못 남겼는지 로그 파일에 쓰기
                    auditLog.getAction(), auditLog.getTargetKey(), auditLog.isSuccess(), e);
        }
    }

    // 대상 번호를 칸 길이(30자)에 맞게 자르기
    private String cut(String key) {
        if (key == null || key.length() <= KEY_MAX) {   // 없거나 30자 이하면
            return key;                                 // 그대로
        }
        return key.substring(0, KEY_MAX);               // 길면 앞 30자만
    }
}
