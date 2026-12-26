package external.staff;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import external.auth.StaffAuthErrorCode;
import external.common.audit.AuditLogEntity;
import external.common.audit.AuditLogService;
import external.common.exception.BusinessException;
import external.employee.EmployeeEntity;
import external.employee.EmployeeRepository;
import external.workstation.PcCert;

// 직원 로그인 · 로그아웃이 감사 로그 ( 접속 기록 ) 에 어떤 줄로 남는지
class StaffAccessLogTest {

    private AuditLogService auditLogService;
    private EmployeeRepository employeeRepository;
    private StaffAccessLog accessLog;
    private final PcCert pc = new PcCert( "BANK-PC-001" , "a".repeat( 64 ) );

    @BeforeEach
    void setUp(){
        auditLogService = mock( AuditLogService.class );
        employeeRepository = mock( EmployeeRepository.class );
        EmployeeEntity employee = mock( EmployeeEntity.class );
        when( employee.getEmployeeId() ).thenReturn( 11L );
        when( employeeRepository.findByEmployeeNo( "TEST-011" ) ).thenReturn( Optional.of( employee ) );
        accessLog = new StaffAccessLog( auditLogService , employeeRepository );
    }

    @Test
    void 로그인이_끝나면_PC_이름과_직원으로_성공_줄(){
        accessLog.loginOk( "TEST-011" , pc );
        AuditLogEntity row = saved();
        assertEquals( StaffSecurityService.LOGIN , row.getAction() );
        assertEquals( 11L , row.getEmployeeId() );
        assertEquals( "PC" , row.getTargetType() );
        assertEquals( "BANK-PC-001" , row.getTargetKey() );
        assertTrue( row.isSuccess() );
    }

    @Test
    void 실패는_에러_코드로_남고_모르는_사번이면_직원_칸이_빈다(){
        accessLog.loginFailed( "NOPE-999" , null , new BusinessException( StaffAuthErrorCode.LOGIN_FAIL ) , "login" );
        AuditLogEntity row = saved();
        assertFalse( row.isSuccess() );
        assertEquals( "LOGIN_FAIL" , row.getErrorCode() );
        assertNull( row.getEmployeeId() );
        assertNull( row.getTargetKey() );                    // 인증서가 없었음 ==>> 화면에는 미등록 PC
    }

    @Test
    void 저장이_실패해도_로그인은_막지_않는다(){
        doThrow( new RuntimeException( "DB down" ) ).when( auditLogService ).saveLog( any() );
        assertDoesNotThrow( () -> { accessLog.loginOk( "TEST-011" , pc ); } );
    }

    private AuditLogEntity saved(){
        ArgumentCaptor<AuditLogEntity> captor = ArgumentCaptor.forClass( AuditLogEntity.class );
        verify( auditLogService ).saveLog( captor.capture() );
        return captor.getValue();
    }

    private static <T> T any(){ return org.mockito.ArgumentMatchers.any(); }
}
