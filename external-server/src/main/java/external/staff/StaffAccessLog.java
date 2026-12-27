package external.staff;

import org.springframework.stereotype.Component;

import external.common.audit.AuditLogEntity;
import external.common.audit.AuditLogService;
import external.common.exception.BusinessException;
import external.common.exception.CommonErrorCode;
import external.common.log.LoginPerson;
import external.common.log.RequestInfo;
import external.employee.EmployeeEntity;
import external.employee.EmployeeRepository;
import external.workstation.PcCert;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/*
    직원 로그인 · 로그아웃을 감사 로그에 남긴다 ( 접속 기록 화면이 이 줄을 읽는다 )
    @Audit 는 로그인한 직원을 토큰에서 찾는데 , 로그인 할 때는 아직 토큰이 없어서 사번으로 직원을 찾아 직접 남긴다
    대상 = PC 이름 ( 인증서가 없으면 빈 칸 ) , 남기다 실패해도 로그인은 그대로 진행한다 ( AuditAspect 와 같은 원칙 )
*/
@Slf4j
@Component
@RequiredArgsConstructor
public class StaffAccessLog {

    private final AuditLogService auditLogService;
    private final EmployeeRepository employeeRepository;

//  로그인 끝 ( 인증번호까지 맞음 )
    public void loginOk( String employeeNo , PcCert cert ){
        save( findId( employeeNo ) , StaffSecurityService.LOGIN , cert , null , "otp" );
    }

//  로그인 실패 ( 비번 단계든 인증번호 단계든 )
    public void loginFailed( String employeeNo , PcCert cert , RuntimeException error , String step ){
        String code = error instanceof BusinessException business ? business.getErrorCode().name() : CommonErrorCode.INTERNAL_ERROR.name();
        save( findId( employeeNo ) , StaffSecurityService.LOGIN , cert , code , step );
    }

//  로그아웃 ( 토큰 쿠키가 남아 있으면 그 직원 , 없으면 빈 칸 )
    public void logout( PcCert cert ){
        save( LoginPerson.findNow().employeeId() , StaffSecurityService.LOGOUT , cert , null , "logout" );
    }

//  사번 ==>> 직원 번호 ( 없는 사번이면 null )
    private Long findId( String employeeNo ){
        if( employeeNo == null ){ return null; }
        return employeeRepository.findByEmployeeNo( employeeNo ).map( EmployeeEntity::getEmployeeId ).orElse( null );
    }

//  한 줄 남기기 ( errorCode 가 null 이면 성공 )
    private void save( Long employeeId , String action , PcCert cert , String errorCode , String step ){
        String pc = cert == null ? null : cert.name();
        String method = "StaffAuthController." + step;
        try {
            if( errorCode == null ){
                auditLogService.saveLog( AuditLogEntity.succeeded( employeeId , null , action , "PC" , pc ,
                        RequestInfo.getRequestId() , RequestInfo.getSourceIp() , method ) );
            } else {
                auditLogService.saveLog( AuditLogEntity.failed( employeeId , null , action , "PC" , pc , errorCode ,
                        RequestInfo.getRequestId() , RequestInfo.getSourceIp() , method ) );
            }
        } catch( Exception e ){
            log.error( "직원 접속 기록 저장 실패 action={} success={}" , action , errorCode == null , e );
        }
    }
}
