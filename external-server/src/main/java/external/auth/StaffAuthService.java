package external.auth;

import external.auth.dto.*;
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
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
public class StaffAuthService {

    private final StaffLoginStore store;                        // 직원 로그인 메모장 (Redis)
    private final EmployeeRepository employeeRepository;        // 직원 찾기
    private final PasswordEncoder passwordEncoder;
    private final RoleRepository roleRepository;                // 지금 직급 찾기
    private static final int MAX_FAILS = 5;                     // 비번 최대 틀린 횟수
    private final SmsSender smsSender;                          // 솔라피로 문자 보내기 (회원가입 때 쓰던 것)
    private final TokenService tokenService;                    // JWT 토큰 만들기 (고객 로그인 때 쓰던 것)
    private static final SecureRandom RANDOM = new SecureRandom(); // SecureRandom: 맞히기 어려운 난수 만들기
    private final WorkstationService workstationService;        // 회사 PC인지 확인

    // 직원 로그인 1단계: 회사 PC인지 보고, 사번·비번 확인하고 인증번호 문자 보내기
    public StaffLoginResponse checkPassword(PcCert cert, StaffLoginRequest request) {
        workstationService.checkPc(cert);                       // 등록된 PC가 아니면 여기서 403
        return sendCode(request);
    }

    // 사번·비번 확인하고 인증번호 문자 보내기
    public StaffLoginResponse sendCode(StaffLoginRequest request) {
        String employeeNo = request.employeeNo();                              // 사번 (Redis 키에도 씀)

        // 1~5. 잠금·비번·직급 확인
        EmployeeEntity employee = checkLogin(request);

        // 6. 30초 안에 다시 요청하면 문자 안 보내고 거절
        if (!store.startWait(employeeNo)) {
            throw new BusinessException(OtpErrorCode.RESEND_TOO_SOON);                  // 429 (회원가입 인증번호 에러 다시 씀)
        }

        // 7. 비번 통과 표시 남기기 (5분, 값은 직원 번호)
        store.markPass(employeeNo, employee.getEmployeeId());

        // 8. 6자리 인증번호를 만들어 해시로 저장 (3분)
        String code = makeCode();                                               // 000000~999999
        store.saveCode(employeeNo, passwordEncoder.encode(code));               // 번호 자체는 저장 안 하고 해시만

        // 9. 진짜 번호로 문자 보내기 (실패하면 대기·인증번호·통과 표시를 지우고 에러는 그대로)
        String to = employee.getPhone().replaceAll("[^0-9]", "");              // 하이픈 빼고 숫자만 (솔라피용)
        try {
            smsSender.send(to, "[FINK] 직원 로그인 인증번호 " + code + " (3분 안에 입력해 주세요)");
        } catch (BusinessException e) {
            store.deleteWait(employeeNo);                                       // 바로 다시 시도할 수 있게
            store.deleteCode(employeeNo);                                       // 안 간 번호는 지우기
            store.deletePass(employeeNo);                                       // 통과 표시도 지우기 (처음부터 다시)
            throw e;                                                            // 502 SEND_FAILED는 그대로 웹에 알림
        }

        // 10. 가린 번호와 남은 시간으로 답하기
        return StaffLoginResponse.sent(employee.hidePhone(),                   // 010-****-4412
                StaffLoginStore.CODE_TIME.toSeconds());   // 180
    }

    // 잠금·사번·비번·직급 확인하고 직원 돌려주기 (일반 로그인과 체험 계정 로그인이 같이 씀)
    public EmployeeEntity checkLogin(StaffLoginRequest request) {
        String employeeNo = request.employeeNo();                              // 사번 (Redis 키에도 씀)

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

        return employee;
    }

    // 인증번호 확인하고 직원 번호 돌려주기
    public Long checkCode(StaffOtpRequest request) {
        String employeeNo = request.employeeNo();

        // 1. 비번 통과 표시가 있어야 함 (없으면 비번 단계를 안 했거나 5분 지남)
        Long employeeId = store.findPass(employeeNo);
        if (employeeId == null) {
            throw new BusinessException(StaffAuthErrorCode.PASSWORD_NOT_DONE);  // 400
        }

        // 2. 저장된 인증번호 해시 꺼내기 (없으면 3분 지남)
        String hash = store.findCode(employeeNo);
        if (hash == null) {
            throw new BusinessException(OtpErrorCode.CODE_NOT_FOUND);           // 400 다시 요청해 주세요
        }

        // 3. 인증번호가 틀리면 실패 세기, 5번째면 번호와 통과 표시를 지워 비번부터 다시
        if (!passwordEncoder.matches(request.code(), hash)) {
            long fails = store.addCodeFail(employeeNo);                         // 틀린 횟수 +1
            if (fails >= MAX_FAILS) {                                           // 5번째면
                store.deleteCode(employeeNo);                                   // 이 번호는 이제 못 씀
                store.deletePass(employeeNo);                                   // 비번 단계부터 다시
                throw new BusinessException(OtpErrorCode.TOO_MANY_FAILS);       // 429
            }
            throw new BusinessException(OtpErrorCode.CODE_WRONG);               // 400
        }

        // 4. 맞았으면 인증번호와 통과 표시 지우기 (한 번 쓴 건 다시 못 쓰게)
        store.deleteCode(employeeNo);
        store.deletePass(employeeNo);

        return employeeId;
    }

    // 직원 로그인 2단계: 회사 PC인지 다시 보고, 인증번호 확인하고 토큰 만들기
    public StaffOtpResult checkOtp(PcCert cert, StaffOtpRequest request) {
        workstationService.checkPc(cert);                       // 다른 PC에서 2단계만 보내는 것 막기
        Long employeeId = checkCode(request);

        // 5. 직원 다시 찾기 (이름을 답에 넣으려고)
        EmployeeEntity employee = employeeRepository.findById(employeeId)
                .orElseThrow(() -> new BusinessException(StaffAuthErrorCode.LOGIN_FAIL)); // 그사이 직원 줄이 사라졌으면 401

        return makeLogin(employee);
    }

    // 로그인 끝: 직급 확인하고 토큰과 이름·직급 만들기 (일반 로그인과 체험 계정 로그인이 같이 씀)
    public StaffOtpResult makeLogin(EmployeeEntity employee) {
        Long employeeId = employee.getEmployeeId();

        // 6. 토큰을 만드는 지금 기준으로 직급 다시 찾기
        String role = findNowRole(employee);

        // 7. 토큰 만들기 (sub = 직원 번호, role = STAFF)
        String token = tokenService.createAccessToken(employeeId, "STAFF");

        // 8. 토큰(쿠키용)과 이름·직급(본문용)을 같이 돌려줌
        return new StaffOtpResult(token,
                new StaffOtpResponse(employee.getName(), role));                          // "김하늘", "사원"
    }

    // 사번으로 직원 찾기 (체험 계정 버튼이 씀)
    public EmployeeEntity findEmployee(String employeeNo) {
        return employeeRepository.findByEmployeeNo(employeeNo)
                .orElseThrow(() -> new BusinessException(StaffAuthErrorCode.LOGIN_FAIL)); // 401
    }

    // 지금 직급 ("사원" 또는 "팀장", 없으면 거절)
    public String findNowRole(EmployeeEntity employee) {
        return roleRepository.findNowRole(employee.getEmployeeId(), LocalDateTime.now())
                .map(RoleEntity::getRole)
                .orElseThrow(() -> new BusinessException(StaffAuthErrorCode.NO_ROLE));    // 403
    }


    // 000000 ~ 999999 중 하나의 6자리 만들기
    private String makeCode() {
        int number = RANDOM.nextInt(1_000_000);                                 // 0 ~ 999999
        return String.format("%06d", number);                                   // 앞을 0으로 채워 6자리 (234 → 000234)
    }
}
