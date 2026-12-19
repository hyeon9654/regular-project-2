package external.workstation;

import external.workstation.dto.PcMakeRequest;
import external.workstation.dto.PcMakeResponse;
import external.workstation.dto.PcResponse;
import external.workstation.dto.PcStopRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

// 로그인한 직원의 PC 관리 주소 (/api/staff/** 는 STAFF 토큰만 통과)
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/staff/pcs")
public class PcController {

    private final PcService pcService;                      // PC 목록·해지

    // PC 전체 목록 보기
    @GetMapping
    public List<PcResponse> findAll(@AuthenticationPrincipal Jwt jwt) {
        Long employeeId = Long.valueOf(jwt.getSubject());   // 토큰 sub = 직원 번호
        return pcService.findAll(employeeId);               // 팀장이 아니면 서비스가 403을 던짐
    }

    // 새 PC 등록하고 인증서 파일 받기
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)                     // 성공하면 201
    public PcMakeResponse makePc(@AuthenticationPrincipal Jwt jwt,           // 누가 등록하는지
                                 @Valid @RequestBody PcMakeRequest body) {   // 새 PC 이름
        Long employeeId = Long.valueOf(jwt.getSubject());   // 토큰 sub = 직원 번호
        return pcService.makePc(employeeId, body.name());   // 이름·비밀번호·파일 돌려주기
    }

    // PC 해지하기
    @PostMapping("/stop")
    @ResponseStatus(HttpStatus.NO_CONTENT)                  // 성공하면 204 (본문 없음)
    public void stop(@AuthenticationPrincipal Jwt jwt,                    // 누가 해지하는지
                     @Valid @RequestBody PcStopRequest body) {            // 어느 PC를 해지할지
        Long employeeId = Long.valueOf(jwt.getSubject());   // 토큰 sub = 직원 번호
        pcService.stop(employeeId, body.name());            // 해지하기
    }
}