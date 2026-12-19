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

    // 이 PC가 등록됐는지 알려 주기
    @GetMapping
    public PcStateResponse findState(HttpServletRequest request) {
        PcCert cert = pcCertReader.read(request);           // 헤더에서 인증서 읽기 (없으면 null)
        return workstationService.findState(cert);          // 상태를 찾아서 답하기
    }
}