package external.auth;

import external.auth.dto.StaffLoginRequest;
import external.auth.dto.StaffOtpResult;
import external.common.audit.Audit;
import external.common.audit.AuditTarget;
import external.employee.EmployeeEntity;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

// 체험 계정 로그인: PC 인증서와 문자 인증 없이 사번·비번만 보고 바로 토큰
// (StaffAuthService 안에서 부르면 @Audit가 안 걸려서 따로 둔 클래스)
@Service
@RequiredArgsConstructor
public class DemoLoginService {

    private final StaffAuthService staffAuthService;            // 비번 확인·토큰 만들기는 일반 로그인 것을 그대로 씀

    @Audit("체험 계정 로그인")                                    // 성공·실패를 감사로그에 남김 (대상 = 사번)
    public StaffOtpResult login(@AuditTarget("사번") String employeeNo, StaffLoginRequest request) {
        EmployeeEntity employee = staffAuthService.checkLogin(request);   // 잠금·비번·직급 확인 (틀리면 5번에 잠김도 그대로)
        return staffAuthService.makeLogin(employee);                      // 토큰 + 이름·직급
    }
}
