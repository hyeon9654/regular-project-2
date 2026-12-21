package external.auth;

import external.auth.dto.StaffLoginRequest;
import external.auth.dto.StaffLoginResponse;
import external.auth.dto.StaffOtpRequest;
import external.auth.dto.StaffOtpResult;
import external.common.exception.BusinessException;
import external.employee.EmployeeEntity;
import external.employee.EmployeeRepository;
import external.employee.RoleEntity;
import external.employee.RoleRepository;
import external.otp.OtpErrorCode;
import external.security.TokenService;
import external.sms.SmsSender;
import external.workstation.PcCert;
import external.workstation.WorkstationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

// 완료 조건 4, 5, 6: 서비스 단위 (sendCode·checkOtp 동작 유지, 체험 로그인 서비스 판정)
class StaffAuthServiceSplitTest {

    private StaffLoginStore store;
    private EmployeeRepository employeeRepository;
    private PasswordEncoder passwordEncoder;
    private RoleRepository roleRepository;
    private SmsSender smsSender;
    private TokenService tokenService;
    private WorkstationService workstationService;
    private StaffAuthService service;
    private DemoLoginService demoLoginService;

    private EmployeeEntity employee;
    private RoleEntity role;

    @BeforeEach
    void setUp() {
        store = mock(StaffLoginStore.class);
        employeeRepository = mock(EmployeeRepository.class);
        passwordEncoder = mock(PasswordEncoder.class);
        roleRepository = mock(RoleRepository.class);
        smsSender = mock(SmsSender.class);
        tokenService = mock(TokenService.class);
        workstationService = mock(WorkstationService.class);
        service = new StaffAuthService(store, employeeRepository, passwordEncoder, roleRepository,
                smsSender, tokenService, workstationService);
        demoLoginService = new DemoLoginService(service);

        employee = mock(EmployeeEntity.class);
        when(employee.getEmployeeId()).thenReturn(7L);
        when(employee.getName()).thenReturn("김하늘");
        when(employee.getPwHash()).thenReturn("HASH");
        when(employee.getPhone()).thenReturn("010-2190-4412");
        when(employee.hidePhone()).thenReturn("010-****-4412");
        role = mock(RoleEntity.class);
        when(role.getRole()).thenReturn("팀장");
    }

    private void 비번_맞음(String no) {
        when(store.isLocked(no)).thenReturn(false);
        when(employeeRepository.findByEmployeeNo(no)).thenReturn(Optional.of(employee));
        when(passwordEncoder.matches("pw", "HASH")).thenReturn(true);
        when(roleRepository.findNowRole(eq(7L), any(LocalDateTime.class))).thenReturn(Optional.of(role));
    }

    // ---- 완료 조건 6: sendCode ----
    @Test
    void sendCode는_대기확인_통과표시_인증번호저장_문자발송_후_sent를_돌려준다() {
        비번_맞음("E1");
        when(store.startWait("E1")).thenReturn(true);
        when(passwordEncoder.encode(anyString())).thenReturn("CODE-HASH");

        StaffLoginResponse res = service.sendCode(new StaffLoginRequest("E1", "pw"));

        assertThat(res.phone()).isEqualTo("010-****-4412");
        assertThat(res.seconds()).isEqualTo(180);
        assertThat(res.staff()).isNull();

        InOrder order = inOrder(store, smsSender);
        order.verify(store).clearFail("E1");
        order.verify(store).startWait("E1");
        order.verify(store).markPass("E1", 7L);
        order.verify(store).saveCode("E1", "CODE-HASH");
        order.verify(smsSender).send(eq("01021904412"), anyString());
        verify(tokenService, never()).createAccessToken(any(), any());
    }

    @Test
    void sendCode는_30초_안에_다시_요청하면_RESEND_TOO_SOON이고_문자를_보내지_않는다() {
        비번_맞음("E1");
        when(store.startWait("E1")).thenReturn(false);

        assertThatThrownBy(() -> service.sendCode(new StaffLoginRequest("E1", "pw")))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(OtpErrorCode.RESEND_TOO_SOON);

        verify(store, never()).markPass(anyString(), any());
        verify(store, never()).saveCode(anyString(), anyString());
        verify(smsSender, never()).send(anyString(), anyString());
    }

    @Test
    void checkPassword는_PC확인을_먼저_하고_sendCode로_이어진다() {
        비번_맞음("E1");
        when(store.startWait("E1")).thenReturn(true);
        when(passwordEncoder.encode(anyString())).thenReturn("CODE-HASH");
        PcCert cert = new PcCert("PC", "h");

        StaffLoginResponse res = service.checkPassword(cert, new StaffLoginRequest("E1", "pw"));

        assertThat(res.staff()).isNull();
        InOrder order = inOrder(workstationService, employeeRepository, smsSender);
        order.verify(workstationService).checkPc(cert);
        order.verify(employeeRepository).findByEmployeeNo("E1");
        order.verify(smsSender).send(anyString(), anyString());
    }

    // ---- 완료 조건 6: checkOtp ----
    @Test
    void checkOtp는_인증번호가_맞으면_makeLogin으로_토큰과_이름_직급을_돌려준다() {
        when(store.findPass("E1")).thenReturn(7L);
        when(store.findCode("E1")).thenReturn("CODE-HASH");
        when(passwordEncoder.matches("123456", "CODE-HASH")).thenReturn(true);
        when(employeeRepository.findById(7L)).thenReturn(Optional.of(employee));
        when(roleRepository.findNowRole(eq(7L), any(LocalDateTime.class))).thenReturn(Optional.of(role));
        when(tokenService.createAccessToken(7L, "STAFF")).thenReturn("TOKEN-1");
        PcCert cert = new PcCert("PC", "h");

        StaffOtpResult result = service.checkOtp(cert, new StaffOtpRequest("E1", "123456"));

        assertThat(result.accessToken()).isEqualTo("TOKEN-1");
        assertThat(result.body().name()).isEqualTo("김하늘");
        assertThat(result.body().role()).isEqualTo("팀장");
        verify(workstationService).checkPc(cert);
        verify(store).deleteCode("E1");
        verify(store).deletePass("E1");
    }

    // ---- 완료 조건 4: 체험 로그인 서비스에서도 실패 횟수·잠금 ----
    @Test
    void 체험_로그인_서비스는_비번이_틀리면_LOGIN_FAIL을_던지고_실패를_센다() {
        when(store.isLocked("DEMO")).thenReturn(false);
        when(employeeRepository.findByEmployeeNo("DEMO")).thenReturn(Optional.of(employee));
        when(passwordEncoder.matches("bad", "HASH")).thenReturn(false);
        when(store.addFail("DEMO")).thenReturn(2L);

        assertThatThrownBy(() -> demoLoginService.login("DEMO", new StaffLoginRequest("DEMO", "bad")))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(StaffAuthErrorCode.LOGIN_FAIL);
        verify(store).addFail("DEMO");
        verify(store, never()).lock(anyString());
    }

    @Test
    void 체험_로그인_서비스는_5번째로_틀리면_잠그고_PASSWORD_LOCKED를_던진다() {
        when(store.isLocked("DEMO")).thenReturn(false);
        when(employeeRepository.findByEmployeeNo("DEMO")).thenReturn(Optional.of(employee));
        when(passwordEncoder.matches("bad", "HASH")).thenReturn(false);
        when(store.addFail("DEMO")).thenReturn(5L);

        assertThatThrownBy(() -> demoLoginService.login("DEMO", new StaffLoginRequest("DEMO", "bad")))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(StaffAuthErrorCode.PASSWORD_LOCKED);
        verify(store).lock("DEMO");
    }

    @Test
    void 체험_로그인_서비스는_없는_사번이어도_LOGIN_FAIL이고_실패를_센다() {
        when(store.isLocked("DEMO")).thenReturn(false);
        when(employeeRepository.findByEmployeeNo("DEMO")).thenReturn(Optional.empty());
        when(store.addFail("DEMO")).thenReturn(1L);

        assertThatThrownBy(() -> demoLoginService.login("DEMO", new StaffLoginRequest("DEMO", "pw")))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(StaffAuthErrorCode.LOGIN_FAIL);
        verify(store).addFail("DEMO");
    }

    // ---- 완료 조건 5 ----
    @Test
    void 체험_로그인_서비스는_지금_직급이_없으면_NO_ROLE을_던지고_토큰을_만들지_않는다() {
        비번_맞음("DEMO");
        when(roleRepository.findNowRole(eq(7L), any(LocalDateTime.class))).thenReturn(Optional.empty());

        assertThatThrownBy(() -> demoLoginService.login("DEMO", new StaffLoginRequest("DEMO", "pw")))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(StaffAuthErrorCode.NO_ROLE);
        verify(tokenService, never()).createAccessToken(any(), any());
    }

    @Test
    void 체험_로그인_서비스는_성공하면_문자와_PC확인_없이_토큰을_돌려준다() {
        비번_맞음("DEMO");
        when(tokenService.createAccessToken(7L, "STAFF")).thenReturn("TOKEN-D");

        StaffOtpResult result = demoLoginService.login("DEMO", new StaffLoginRequest("DEMO", "pw"));

        assertThat(result.accessToken()).isEqualTo("TOKEN-D");
        assertThat(result.body().name()).isEqualTo("김하늘");
        assertThat(result.body().role()).isEqualTo("팀장");
        verify(workstationService, never()).checkPc(any());
        verify(smsSender, never()).send(anyString(), anyString());
        verify(store, never()).startWait(anyString());
        verify(store, never()).markPass(anyString(), any());
    }
}
