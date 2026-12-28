package external.auth;

import external.common.exception.GlobalExceptionHandler;
import external.employee.EmployeeEntity;
import external.employee.EmployeeRepository;
import external.employee.RoleEntity;
import external.employee.RoleRepository;
import external.security.TokenService;
import external.sms.SmsSender;
import external.staff.StaffAccessLog;
import external.workstation.PcCert;
import external.workstation.PcCertReader;
import external.workstation.WorkstationService;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 완료 조건 2, 3, 4, 5, 7: 컨트롤러 + 실제 DemoAccount/DemoLoginService/StaffAuthService (바깥 의존만 가짜)
class StaffDemoLoginControllerTest {

    private static final String DEMO_NO = "DEMO001";
    private static final String NORMAL_NO = "E1001";

    private StaffLoginStore store;
    private EmployeeRepository employeeRepository;
    private PasswordEncoder passwordEncoder;
    private RoleRepository roleRepository;
    private SmsSender smsSender;
    private TokenService tokenService;
    private WorkstationService workstationService;
    private PcCertReader pcCertReader;
    private StaffAuthService staffAuthService;
    private StaffAuthController controller;
    private MockMvc mockMvc;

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
        pcCertReader = mock(PcCertReader.class);

        staffAuthService = spy(new StaffAuthService(store, employeeRepository, passwordEncoder,
                roleRepository, smsSender, tokenService, workstationService));
        DemoLoginService demoLoginService = new DemoLoginService(staffAuthService);
        DemoAccount demoAccount = new DemoAccount(DEMO_NO,
                LocalDateTime.now().plusDays(1).withNano(0).toString());

        controller = new StaffAuthController(staffAuthService, pcCertReader,
                demoAccount, demoLoginService, mock(StaffAccessLog.class));
        ReflectionTestUtils.setField(controller, "accessTokenTime", Duration.ofMinutes(15));
        ReflectionTestUtils.setField(controller, "cookieSecure", false);

        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();

        employee = mock(EmployeeEntity.class);
        when(employee.getEmployeeId()).thenReturn(7L);
        when(employee.getName()).thenReturn("김체험");
        when(employee.getPwHash()).thenReturn("HASH");
        when(employee.getPhone()).thenReturn("010-2190-4412");
        when(employee.hidePhone()).thenReturn("010-****-4412");

        role = mock(RoleEntity.class);
        when(role.getRole()).thenReturn("사원");
    }

    private String body(String no, String pw) {
        return "{\"employeeNo\":\"" + no + "\",\"password\":\"" + pw + "\"}";
    }

    private void 비번_맞는_직원(String no) {
        when(store.isLocked(no)).thenReturn(false);
        when(employeeRepository.findByEmployeeNo(no)).thenReturn(Optional.of(employee));
        when(passwordEncoder.matches("pw1234", "HASH")).thenReturn(true);
        when(roleRepository.findNowRole(eq(7L), any(LocalDateTime.class))).thenReturn(Optional.of(role));
        when(tokenService.createAccessToken(7L, "STAFF")).thenReturn("TOKEN-XYZ");
    }

    // ---- 완료 조건 2 ----
    @Test
    void 체험_계정은_인증서_확인과_문자_없이_바로_로그인되고_토큰_쿠키를_받는다() throws Exception {
        비번_맞는_직원(DEMO_NO);

        MvcResult result = mockMvc.perform(post("/api/auth/staff/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(DEMO_NO, "pw1234")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.staff.name").value("김체험"))
                .andExpect(jsonPath("$.staff.role").value("사원"))
                .andExpect(jsonPath("$.phone").doesNotExist())
                .andExpect(jsonPath("$.seconds").value(0))
                .andReturn();

        String cookie = result.getResponse().getHeader(HttpHeaders.SET_COOKIE);
        assertThat(cookie).isNotNull();
        assertThat(cookie).startsWith("accessToken=TOKEN-XYZ");
        assertThat(cookie).contains("HttpOnly");
        assertThat(cookie).contains("SameSite=Strict");
        assertThat(cookie).contains("Max-Age=900");
        assertThat(cookie).contains("Path=/");

        verify(pcCertReader, never()).read(any(HttpServletRequest.class));
        verify(workstationService, never()).checkPc(any());
        verify(staffAuthService, never()).checkPassword(any(), any());
        verify(smsSender, never()).send(anyString(), anyString());
        verify(store, never()).startWait(anyString());
        verify(store, never()).saveCode(anyString(), anyString());
        verify(store, never()).markPass(anyString(), any());
        verify(store).clearFail(DEMO_NO);
    }

    // ---- 완료 조건 3 ----
    @Test
    void 체험_계정이_아닌_사번은_예전처럼_PC_확인과_문자_발송을_거친다() throws Exception {
        비번_맞는_직원(NORMAL_NO);
        PcCert cert = new PcCert("BANK-PC-001", "abc");
        when(pcCertReader.read(any(HttpServletRequest.class))).thenReturn(cert);
        when(store.startWait(NORMAL_NO)).thenReturn(true);
        when(passwordEncoder.encode(anyString())).thenReturn("CODE-HASH");

        MvcResult result = mockMvc.perform(post("/api/auth/staff/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(NORMAL_NO, "pw1234")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.phone").value("010-****-4412"))
                .andExpect(jsonPath("$.seconds").value(180))
                .andExpect(jsonPath("$.staff").doesNotExist())
                .andReturn();

        assertThat(result.getResponse().getHeader(HttpHeaders.SET_COOKIE)).isNull();
        verify(pcCertReader).read(any(HttpServletRequest.class));
        verify(staffAuthService).checkPassword(eq(cert), any());
        verify(workstationService).checkPc(cert);
        verify(smsSender).send(eq("01021904412"), anyString());
        verify(tokenService, never()).createAccessToken(any(), any());
    }

    @Test
    void 체험_계정이_아닌_사번은_PC_확인에_걸리면_비번도_보지_않는다() throws Exception {
        when(pcCertReader.read(any(HttpServletRequest.class))).thenReturn(null);
        doThrow(new external.common.exception.BusinessException(
                external.workstation.WorkstationErrorCode.DEVICE_NOT_REGISTERED))
                .when(workstationService).checkPc(null);

        mockMvc.perform(post("/api/auth/staff/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(NORMAL_NO, "pw1234")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("DEVICE_NOT_REGISTERED"));

        verify(employeeRepository, never()).findByEmployeeNo(anyString());
        verify(smsSender, never()).send(anyString(), anyString());
    }

    // ---- 완료 조건 4 ----
    @Test
    void 체험_계정도_비번이_틀리면_LOGIN_FAIL이고_틀린_횟수가_늘어난다() throws Exception {
        when(store.isLocked(DEMO_NO)).thenReturn(false);
        when(employeeRepository.findByEmployeeNo(DEMO_NO)).thenReturn(Optional.of(employee));
        when(passwordEncoder.matches("wrong", "HASH")).thenReturn(false);
        when(store.addFail(DEMO_NO)).thenReturn(1L);

        MvcResult result = mockMvc.perform(post("/api/auth/staff/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(DEMO_NO, "wrong")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("LOGIN_FAIL"))
                .andReturn();

        verify(store).addFail(DEMO_NO);
        verify(store, never()).lock(anyString());
        verify(tokenService, never()).createAccessToken(any(), any());
        assertThat(result.getResponse().getHeader(HttpHeaders.SET_COOKIE)).isNull();
    }

    @Test
    void 체험_계정도_비번을_5번째_틀리면_PASSWORD_LOCKED로_잠긴다() throws Exception {
        when(store.isLocked(DEMO_NO)).thenReturn(false);
        when(employeeRepository.findByEmployeeNo(DEMO_NO)).thenReturn(Optional.of(employee));
        when(passwordEncoder.matches("wrong", "HASH")).thenReturn(false);
        when(store.addFail(DEMO_NO)).thenReturn(1L, 2L, 3L, 4L, 5L);

        for (int i = 1; i <= 4; i++) {
            mockMvc.perform(post("/api/auth/staff/login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body(DEMO_NO, "wrong")))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("LOGIN_FAIL"));
        }
        mockMvc.perform(post("/api/auth/staff/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(DEMO_NO, "wrong")))
                .andExpect(status().isLocked())
                .andExpect(jsonPath("$.code").value("PASSWORD_LOCKED"));

        verify(store, times(5)).addFail(DEMO_NO);
        verify(store).lock(DEMO_NO);
    }

    @Test
    void 잠긴_체험_계정은_맞는_비번이어도_PASSWORD_LOCKED이다() throws Exception {
        비번_맞는_직원(DEMO_NO);
        when(store.isLocked(DEMO_NO)).thenReturn(true);

        mockMvc.perform(post("/api/auth/staff/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(DEMO_NO, "pw1234")))
                .andExpect(status().isLocked())
                .andExpect(jsonPath("$.code").value("PASSWORD_LOCKED"));

        verify(passwordEncoder, never()).matches(anyString(), anyString());
        verify(tokenService, never()).createAccessToken(any(), any());
    }

    // ---- 완료 조건 5 ----
    @Test
    void 체험_계정에_지금_직급이_없으면_NO_ROLE이다() throws Exception {
        비번_맞는_직원(DEMO_NO);
        when(roleRepository.findNowRole(eq(7L), any(LocalDateTime.class))).thenReturn(Optional.empty());

        MvcResult result = mockMvc.perform(post("/api/auth/staff/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(DEMO_NO, "pw1234")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("NO_ROLE"))
                .andReturn();

        verify(tokenService, never()).createAccessToken(any(), any());
        assertThat(result.getResponse().getHeader(HttpHeaders.SET_COOKIE)).isNull();
    }

    // ---- 로그인 화면 체험 버튼 ----
    @Test
    void 체험_버튼_스위치가_꺼져_있으면_목록은_비고_로그인은_막힌다() throws Exception {
        비번_맞는_직원(DEMO_NO);

        mockMvc.perform(get("/api/auth/staff/demo"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
        mockMvc.perform(post("/api/auth/staff/demo").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"employeeNo\":\"" + DEMO_NO + "\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("DEMO_CLOSED"));

        verify(tokenService, never()).createAccessToken(any(), any());
    }

    @Test
    void 체험_버튼은_비번이_잠겨_있어도_바로_로그인되고_토큰_쿠키를_받는다() throws Exception {
        비번_맞는_직원(DEMO_NO);
        when(store.isLocked(DEMO_NO)).thenReturn(true);             // 누가 비번을 5번 틀려도 버튼은 계속 됨
        ReflectionTestUtils.setField(controller, "quickLogin", true);

        mockMvc.perform(get("/api/auth/staff/demo"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].employeeNo").value(DEMO_NO))
                .andExpect(jsonPath("$[0].role").value("사원"));
        MvcResult result = mockMvc.perform(post("/api/auth/staff/demo").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"employeeNo\":\"" + DEMO_NO + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("김체험"))
                .andExpect(jsonPath("$.role").value("사원"))
                .andReturn();

        assertThat(result.getResponse().getHeader(HttpHeaders.SET_COOKIE)).startsWith("accessToken=TOKEN-XYZ").contains("HttpOnly");
        verify(smsSender, never()).send(anyString(), anyString());
    }

    @Test
    void 체험_버튼으로는_일반_직원으로_로그인할_수_없다() throws Exception {
        비번_맞는_직원(NORMAL_NO);
        ReflectionTestUtils.setField(controller, "quickLogin", true);

        mockMvc.perform(post("/api/auth/staff/demo").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"employeeNo\":\"" + NORMAL_NO + "\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("DEMO_CLOSED"));

        verify(tokenService, never()).createAccessToken(any(), any());
    }

    // ---- 완료 조건 7 ----
    @Test
    void 로그아웃하면_accessToken_쿠키를_Max_Age_0으로_보낸다() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/staff/logout"))
                .andExpect(status().isNoContent())
                .andReturn();

        String cookie = result.getResponse().getHeader(HttpHeaders.SET_COOKIE);
        assertThat(cookie).isNotNull();
        assertThat(cookie).startsWith("accessToken=;");
        assertThat(cookie).contains("Max-Age=0");
        assertThat(cookie).contains("HttpOnly");
        assertThat(cookie).contains("SameSite=Strict");
        assertThat(cookie).contains("Path=/");
    }
}
