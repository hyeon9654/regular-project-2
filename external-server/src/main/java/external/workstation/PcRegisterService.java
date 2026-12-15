package external.workstation;

import external.auth.StaffAuthService;
import external.auth.dto.StaffLoginRequest;
import external.auth.dto.StaffLoginResponse;
import external.auth.dto.StaffOtpRequest;
import external.common.audit.AuditLogEntity;
import external.common.audit.AuditLogService;
import external.common.exception.BusinessException;
import external.common.log.RequestInfo;
import external.employee.RoleEntity;
import external.employee.RoleRepository;
import external.workstation.dto.PcStateResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
public class PcRegisterService {

    private final StaffAuthService staffAuthService;        // 비번 확인·문자·인증번호 확인 (로그인과 같이 씀)
    private final RoleRepository roleRepository;            // 지금 직급 찾기
    private final WorkstationSaver workstationSaver;        // PC 저장
    private final AuditLogService auditLogService;          // 감사로그 저장

    // PC 등록 1단계: 팀장의 사번·비번 확인하고 문자 보내기
    public StaffLoginResponse sendCode(PcCert cert, StaffLoginRequest request) {
        checkCert(cert);                                    // 인증서가 없으면 문자도 안 보냄
        return staffAuthService.sendCode(request);          // 비번 확인 → 문자
    }

    // PC 등록 2단계: 인증번호 확인하고 이 PC 등록하기
    public PcStateResponse register(PcCert cert, StaffOtpRequest request) {
        // 1. 인증서가 있는지 다시 확인
        checkCert(cert);

        // 2. 인증번호 확인 (틀리면 여기서 에러가 나고 끝)
        Long employeeId = staffAuthService.checkCode(request);

        // 3. 지금 직급이 팀장이 아니면 거절
        boolean leader = roleRepository.findNowRole(employeeId, LocalDateTime.now())
                .map(RoleEntity::isLeader)                  // 직급이 있으면 팀장인지 묻기
                .orElse(false);                             // 직급이 없으면 팀장 아님
        if (!leader) {
            throw new BusinessException(WorkstationErrorCode.LEADER_ONLY);   // 403
        }

        // 4. PC 저장 (이미 등록된 이름이면 409)
        workstationSaver.save(cert);

        // 5. 누가 어느 PC를 등록했는지 감사로그 남기기
        auditLogService.saveLog(AuditLogEntity.succeeded(
                employeeId, null, "PC 등록", "PC", cert.name(),             // 팀장 번호, 고객 없음, 한 일, 대상
                RequestInfo.getRequestId(), RequestInfo.getSourceIp(),     // 요청 번호, 보낸 IP
                "PcRegisterService.register"));                            // 메서드 이름

        // 6. 등록된 PC 이름과 상태로 답하기 (토큰은 안 줌)
        return new PcStateResponse(cert.name(), "등록");
    }

    // 인증서가 없으면 거절
    private void checkCert(PcCert cert) {
        if (cert == null) {
            throw new BusinessException(WorkstationErrorCode.DEVICE_NOT_REGISTERED);   // 403
        }
    }
}