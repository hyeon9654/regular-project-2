package external.auth;

import external.auth.dto.StaffLoginRequest;
import external.auth.dto.StaffLoginResponse;
import external.auth.dto.StaffOtpRequest;
import external.auth.dto.StaffOtpResponse;
import external.auth.dto.StaffOtpResult;
import external.workstation.PcCert;
import external.workstation.PcCertReader;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/auth/staff")
public class StaffAuthController {
    private final StaffAuthService staffAuthService;
    private final PcCertReader pcCertReader;

    @Value("${jwt.access-token-time}")                  // 토큰 유효 시간 15분 (쿠키도 같이 사라지게)
    private Duration accessTokenTime;

    @Value("${jwt.cookie-secure}")                // HTTPS에서만 보낼지 (로컬 false, 배포 true)
    private boolean cookieSecure;

    // 1단계: 사번·비번 확인 → 인증번호 문자
    @PostMapping("/login")
    public StaffLoginResponse login(@Valid @RequestBody StaffLoginRequest body, HttpServletRequest request) {
        PcCert cert = pcCertReader.read(request);               // 헤더에서 인증서 읽기 (없으면 null)
        return staffAuthService.checkPassword(cert, body);
    }

    // 2단계: 인증번호 확인 → 토큰은 쿠키로, 이름·직급은 본문으로
    @PostMapping("/otp")
    public ResponseEntity<StaffOtpResponse> otp(@Valid @RequestBody StaffOtpRequest body, HttpServletRequest request) {
        PcCert cert = pcCertReader.read(request);               // 헤더에서 인증서 읽기 (없으면 null)
        StaffOtpResult result = staffAuthService.checkOtp(cert, body);

        ResponseCookie cookie = ResponseCookie.from("accessToken", result.accessToken())  // ResponseCookie: 쿠키 한 개를 만들어 줌 (이름은 SecurityConfig가 읽는 이름과 같게)
                .httpOnly(true)                         // 브라우저 자바스크립트가 못 읽게
                .secure(cookieSecure)                   // HTTPS에서만 보낼지
                .sameSite("Strict")                     // 다른 사이트에서 온 요청엔 안 붙게
                .path("/")                              // 서버1의 모든 주소에 붙게
                .maxAge(accessTokenTime)                // 15분 뒤 브라우저가 지움
                .build();

        return ResponseEntity.ok()                                          // ResponseEntity: 상태·헤더·본문을 같이 정해서 답함
                .header(HttpHeaders.SET_COOKIE, cookie.toString())          // Set-Cookie 헤더로 쿠키 보내기
                .body(result.body());                                       // 이름·직급
    }

    // 로그아웃: 같은 이름의 빈 쿠키를 0초로 보내서 브라우저가 지우게 함 (204)
    @PostMapping("/logout")
    public ResponseEntity<Void> logout() {
        ResponseCookie cookie = ResponseCookie.from("accessToken", "")     // 값은 비움
                .httpOnly(true)                         // 만들 때와 같은 설정이어야 같은 쿠키로 알아봄
                .secure(cookieSecure)
                .sameSite("Strict")
                .path("/")
                .maxAge(0)                              // 0초 → 브라우저가 바로 지움
                .build();

        return ResponseEntity.noContent()                                   // 204 본문 없음
                .header(HttpHeaders.SET_COOKIE, cookie.toString())          // 지우는 쿠키 보내기
                .build();
    }
}