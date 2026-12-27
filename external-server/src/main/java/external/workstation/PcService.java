package external.workstation;

import external.auth.DemoAccount;
import external.common.audit.Audit;
import external.common.audit.AuditTarget;
import external.common.exception.BusinessException;
import external.employee.EmployeeEntity;
import external.employee.EmployeeRepository;
import external.employee.RoleEntity;
import external.employee.RoleRepository;
import external.workstation.dto.PcMakeResponse;
import external.workstation.dto.PcResponse;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.security.GeneralSecurityException;
import java.time.LocalDateTime;
import java.util.List;

// 등록된 PC 목록 보기와 해지 (팀장만)
@Service
@RequiredArgsConstructor
public class PcService {

    private final WorkstationRepository workstationRepository;   // 등록 PC 찾기
    private final RoleRepository roleRepository;                 // 지금 직급 찾기
    private final PcCertMaker pcCertMaker;                       // 열쇠·인증서·pfx 만들기
    private final PcCertReader pcCertReader;                     // 인증서 해시 만들기
    private final WorkstationSaver workstationSaver;             // PC 등록하기
    private final EmployeeRepository employeeRepository;         // 사번 찾기
    private final DemoAccount demoAccount;                       // 체험 계정인지 묻기

    // PC 전체 목록 보기
    public List<PcResponse> findAll(Long employeeId) {
        // 1. 팀장이 아니면 거절
        checkLeader(employeeId);

        // 2. 이름 순서로 찾아서, 화면에 보낼 값만 골라 담기
        return workstationRepository.findAllByOrderByDeviceName().stream()   // PC를 한 줄씩 꺼내기
                .map(pc -> new PcResponse(pc.getDeviceName(), pc.getStatus(), pc.getCreatedAt()))   // 이름·상태·시각만 담기 (해시는 뺌)
                .toList();                                                   // 다시 목록으로 모으기
    }
    // PC 해지하기 (잃어버린 PC를 못 쓰게)
    @Audit("PC 해지")                                             // 성공·실패를 감사로그에 자동으로 남김
    @Transactional
    public void stop(Long employeeId, @AuditTarget("PC") String name) {   // @AuditTarget: 이 이름이 대상이라고 감사로그에 표시
        // 1. 팀장이 아니거나 체험 계정이면 거절
        checkLeader(employeeId);
        checkNotDemo(employeeId);

        // 2. 이름으로 PC 찾기, 없으면 거절
        WorkstationEntity pc = workstationRepository.findByDeviceName(name)
                .orElseThrow(() -> new BusinessException(WorkstationErrorCode.PC_NOT_FOUND));   // 404

        // 3. 이미 해지됐으면 거절
        if (!pc.isOn()) {
            throw new BusinessException(WorkstationErrorCode.PC_ALREADY_STOPPED);   // 409
        }

        // 4. 해지하기 (save를 안 불러도 DB에 반영됨)
        pc.stop();
    }

    // 새 PC 등록하고 인증서 파일 만들기
    @Audit("PC 등록")
    public PcMakeResponse makePc(Long employeeId, @AuditTarget("PC") String name) {
        // 1. 팀장이 아니거나 체험 계정이면 거절
        checkLeader(employeeId);
        checkNotDemo(employeeId);

        // 2. 새 PC의 열쇠와 인증서 만들기
        PcKit kit = pcCertMaker.make(name);

        // 3. 비밀번호를 만들어 pfx 파일로 잠그기
        String password = pcCertMaker.makePassword();
        byte[] file = pcCertMaker.makeFile(kit, password);

        // 4. DB에 등록하기 (이미 등록된 이름이면 409)
        workstationSaver.save(new PcCert(name, findHash(kit)));

        // 5. 팀장에게 줄 것 돌려주기
        return new PcMakeResponse(name, password, file);
    }

    // 인증서의 해시 구하기
    private String findHash(PcKit kit) {
        try {
            return pcCertReader.makeHash(kit.cert());            // 로그인 때와 같은 방법으로 만들기
        } catch (GeneralSecurityException e) {
            throw new BusinessException(WorkstationErrorCode.CERT_MAKE_FAIL);   // 500
        }
    }

    // 지금 직급이 팀장이 아니면 거절
    private void checkLeader(Long employeeId) {
        boolean leader = roleRepository.findNowRole(employeeId, LocalDateTime.now())   // 지금 직급 한 줄
                .map(RoleEntity::isLeader)                       // 직급이 있으면 팀장인지 묻기
                .orElse(false);                                  // 직급이 없으면 팀장 아님
        if (!leader) {
            throw new BusinessException(WorkstationErrorCode.LEADER_ONLY);   // 403
        }
    }

    // 체험 계정이면 거절 (PC 목록은 볼 수 있지만 등록·해지는 못 함)
    private void checkNotDemo(Long employeeId) {
        String employeeNo = employeeRepository.findById(employeeId)
                .map(EmployeeEntity::getEmployeeNo)              // 직원이 있으면 사번 꺼내기
                .orElse(null);                                   // 없으면 null
        if (demoAccount.isListed(employeeNo)) {
            throw new BusinessException(WorkstationErrorCode.DEMO_BLOCKED);  // 403
        }
    }


}