package external.auth;

import external.auth.dto.StaffLoginRequest;
import external.auth.dto.StaffLoginResponse;
import external.common.exception.BusinessException;
import external.employee.EmployeeEntity;
import external.employee.EmployeeRepository;
import external.employee.RoleRepository;
import external.otp.OtpErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
public class StaffAuthService {

    private final StaffLoginStore store;                        // 직원 로그인 메모장 (Redis)
    private final EmployeeRepository employeeRepository;        // 직원 찾기
    private final PasswordEncoder passwordEncoder;
    private final RoleRepository roleRepository;                // 지금 직급 찾기
    private static final int MAX_FAILS = 5;                     // 비번 최대 틀린 횟수

    // 직원 로그인 1단계: 사번·비번 확인하고 인증번호 문자 보내기
    public StaffLoginResponse checkPassword(StaffLoginRequest request) {
        String employeeNo = request.employeeNo();                               // 사번 (Redis 키에도 씀)

        // 1. 잠겨 있으면 비번을 보지도 않고 거절
        if (store.isLocked(employeeNo)) {
            throw new BusinessException(StaffAuthErrorCode.PASSWORD_LOCKED);    // 423
        }

        // 2. 사번으로 직원 찾기 (없으면 null)
        EmployeeEntity employee = employeeRepository.findByEmployeeNo(employeeNo).orElse(null);

        // 3. 직원이 없거나 비번이 틀리면 실패 세기
        if (employee == null || !passwordEncoder.matches(request.password(), employee.getPwHash())) {
            long fails = store.addFail(employeeNo);                             // 틀린 횟수 +1
            if (fails >= MAX_FAILS) {                                           // 5번째면
                store.lock(employeeNo);                                         // 30분 잠그기
                throw new BusinessException(StaffAuthErrorCode.PASSWORD_LOCKED);// 423 이번부터 잠김
            }
            throw new BusinessException(StaffAuthErrorCode.LOGIN_FAIL);         // 401 사번·비번 중 뭐가 틀렸는지 안 알려 줌
        }

        // 4. 비번이 맞으면 틀린 횟수 지우기
        store.clearFail(employeeNo);

        // 5. 지금 직급이 있는지 확인 (없으면 퇴사 등으로 보고 거절)
        roleRepository.findNowRole(employee.getEmployeeId(), LocalDateTime.now())       // 지금 시각 기준 가장 최근 직급
                .orElseThrow(() -> new BusinessException(StaffAuthErrorCode.NO_ROLE));  // 403

        // 6. 30초 안에 다시 요청하면 문자 안 보내고 거절
        if (!store.startWait(employeeNo)) {
            throw new BusinessException(OtpErrorCode.RESEND_TOO_SOON);                  // 429 (회원가입 인증번호 에러 다시 씀)
        }

        // 7. 비번 통과 표시 남기기 (5분, 값은 직원 번호)
        store.markPass(employeeNo, employee.getEmployeeId());

        // (S11-3에서 이어서 칠 자리)
        return null;
    }
}