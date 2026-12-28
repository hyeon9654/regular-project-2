package external.auth;

import external.auth.dto.DemoLoginRequest;
import external.auth.dto.DemoStaffResponse;
import external.auth.dto.StaffLoginRequest;
import external.auth.dto.StaffLoginResponse;
import external.auth.dto.StaffOtpRequest;
import external.auth.dto.StaffOtpResponse;
import external.auth.dto.StaffOtpResult;
import external.common.exception.BusinessException;
import external.staff.StaffAccessLog;
import external.workstation.PcCert;
import external.workstation.PcCertReader;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.List;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/auth/staff")
public class StaffAuthController {
    private final StaffAuthService staffAuthService;
    private final PcCertReader pcCertReader;
    private final DemoAccount demoAccount;                      // 발표용 체험 계정인지 묻기
    private final DemoLoginService demoLoginService;            // 체험 계정 로그인 (인증서·문자 없이)
    private final StaffAccessLog staffAccessLog;                // 로그인·로그아웃을 감사 로그에 남기기 (접속 기록 화면)

    @Value("${jwt.access-token-time}")                  // 토큰 유효 시간 15분 (쿠키도 같이 사라지게)
    private Duration accessTokenTime;

    @Value("${jwt.cookie-secure}")                // HTTPS에서만 보낼지 (로컬 false, 배포 true)
    private boolean cookieSecure;

    @Value("${demo.quick-login:false}")           // 로그인 화면에 체험 버튼을 보일지 (안 적으면 꺼짐)
    private boolean quickLogin;

    // 1단계: 사번·비번 확인 → 인증번호 문자 (체험 계정이면 문자 없이 바로 로그인 끝)
    @PostMapping("/login")
    public ResponseEntity<StaffLoginResponse> login(@Valid @RequestBody StaffLoginRequest body, HttpServletRequest request) {
        // 체험 계정: PC 인증서·문자 없이 사번·비번만 보고 토큰 쿠키까지 바로 줌
        if (demoAccount.isDemo(body.employeeNo())) {
            StaffOtpResult result = demoLoginService.login(body.employeeNo(), body);
            return ResponseEntity.ok()
                    .header(HttpHeaders.SET_COOKIE, makeCookie(result.accessToken(), accessTokenTime).toString())  // 토큰 쿠키
                    .body(StaffLoginResponse.done(result.body()));                                                 // 이름·직급
        }

        PcCert cert = pcCertReader.read(request);               // 헤더에서 인증서 읽기 (없으면 null)
        try {
            return ResponseEntity.ok(staffAuthService.checkPassword(cert, body));
        } catch (RuntimeException error) {                      // 등록 안 된 PC·비번 틀림·잠김 → 접속 기록에 실패로 남기고 그대로 던짐
            staffAccessLog.loginFailed(body.employeeNo(), cert, error, "login");
            throw error;
        }
    }

    // 로그인 화면의 체험 버튼 목록 (스위치가 꺼졌거나 기간이 지났으면 빈 목록 → 웹이 버튼을 안 보여 줌)
    @GetMapping("/demo")
    public List<DemoStaffResponse> demoList() {
        return quickLogin ? demoLoginService.list(demoAccount.activeNos()) : List.of();
    }

    // 체험 버튼: 사번·비번 입력 없이 바로 로그인 (설정에 적힌 체험 계정만)
    @PostMapping("/demo")
    public ResponseEntity<StaffOtpResponse> demoLogin(@Valid @RequestBody DemoLoginRequest body) {
        if (!quickLogin || !demoAccount.isDemo(body.employeeNo())) {
            throw new BusinessException(StaffAuthErrorCode.DEMO_CLOSED);   // 403
        }
        StaffOtpResult result = demoLoginService.quickLogin(body.employeeNo());
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, makeCookie(result.accessToken(), accessTokenTime).toString())  // 토큰 쿠키
                .body(result.body());                                                                          // 이름·직급
    }

    // 2단계: 인증번호 확인 → 토큰은 쿠키로, 이름·직급은 본문으로
    @PostMapping("/otp")
    public ResponseEntity<StaffOtpResponse> otp(@Valid @RequestBody StaffOtpRequest body, HttpServletRequest request) {
        PcCert cert = pcCertReader.read(request);               // 헤더에서 인증서 읽기 (없으면 null)
        StaffOtpResult result;
        try {
            result = staffAuthService.checkOtp(cert, body);
        } catch (RuntimeException error) {                      // 인증번호 틀림·만료 → 접속 기록에 실패로 남기고 그대로 던짐
            staffAccessLog.loginFailed(body.employeeNo(), cert, error, "otp");
            throw error;
        }
        staffAccessLog.loginOk(body.employeeNo(), cert);        // 로그인 끝 → 접속 기록

        return ResponseEntity.ok()                                          // ResponseEntity: 상태·헤더·본문을 같이 정해서 답함
                .header(HttpHeaders.SET_COOKIE, makeCookie(result.accessToken(), accessTokenTime).toString())  // Set-Cookie 헤더로 쿠키 보내기
                .body(result.body());                                       // 이름·직급
    }

    // 토큰 쿠키 만들기 (로그인은 15분, 로그아웃은 빈 값 0초)
    private ResponseCookie makeCookie(String token, Duration time) {
        return ResponseCookie.from("accessToken", token)    // ResponseCookie: 쿠키 한 개를 만들어 줌 (이름은 SecurityConfig가 읽는 이름과 같게)
                .httpOnly(true)                         // 브라우저 자바스크립트가 못 읽게
                .secure(cookieSecure)                   // HTTPS에서만 보낼지
                .sameSite("Strict")                     // 다른 사이트에서 온 요청엔 안 붙게
                .path("/")                              // 서버1의 모든 주소에 붙게
                .maxAge(time)                           // 이 시간 뒤 브라우저가 지움
                .build();
    }

    // 로그아웃: 같은 이름의 빈 쿠키를 0초로 보내서 브라우저가 지우게 함 (204)
    @PostMapping("/logout")
    public ResponseEntity<Void> logout(HttpServletRequest request) {
        staffAccessLog.logout(pcCertReader.read(request));                 // 로그아웃 → 접속 기록 (종료)
        ResponseCookie cookie = makeCookie("", Duration.ZERO);             // 같은 설정 + 빈 값 + 0초 → 브라우저가 바로 지움

        return ResponseEntity.noContent()                                   // 204 본문 없음
                .header(HttpHeaders.SET_COOKIE, cookie.toString())          // 지우는 쿠키 보내기
                .build();
    }
}