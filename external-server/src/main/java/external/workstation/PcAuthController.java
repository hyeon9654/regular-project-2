package external.workstation;

import external.auth.dto.StaffLoginRequest;
import external.auth.dto.StaffLoginResponse;
import external.auth.dto.StaffOtpRequest;
import external.workstation.dto.PcStateResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

// 로그인 전 PC 주소
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/auth/staff/pc")
public class PcAuthController {

    private final PcCertReader pcCertReader;                // 요청에서 인증서 읽기
    private final WorkstationService workstationService;    // PC 상태 찾기
    private final PcRegisterService pcRegisterService;      // PC 등록 (문자 보내기, 저장)

    // 이 PC가 등록됐는지 알려 주기
    @GetMapping
    public PcStateResponse findState(HttpServletRequest request) {
        PcCert cert = pcCertReader.read(request);           // 헤더에서 인증서 읽기 (없으면 null)
        return workstationService.findState(cert);          // 상태를 찾아서 답하기
    }

    // PC 등록 1단계: 팀장 사번·비번 확인 → 인증번호 문자
    @PostMapping("/code")
    public StaffLoginResponse sendCode(@Valid @RequestBody StaffLoginRequest body,   // 사번·비번
                                       HttpServletRequest request) {                 // 인증서 헤더를 읽을 요청 전체
        PcCert cert = pcCertReader.read(request);           // 헤더에서 인증서 읽기 (없으면 null)
        return pcRegisterService.sendCode(cert, body);      // null이면 서비스가 403을 던짐
    }

    // PC 등록 2단계: 인증번호 확인 → 이 PC 등록
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)                     // 성공하면 200 대신 201로 답하게 함
    public PcStateResponse register(@Valid @RequestBody StaffOtpRequest body,        // 사번·인증번호 6자리
                                    HttpServletRequest request) {                    // 인증서 헤더를 읽을 요청 전체
        PcCert cert = pcCertReader.read(request);           // 1단계와 같은 방법으로 다시 읽기
        return pcRegisterService.register(cert, body);      // 등록하고 PC 이름·상태로 답하기
    }
}