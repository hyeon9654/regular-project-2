package external.workstation;

import external.common.exception.BusinessException;
import external.employee.RoleEntity;
import external.employee.RoleRepository;
import external.workstation.dto.PcResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

// 등록된 PC 목록 보기와 해지 (팀장만)
@Service
@RequiredArgsConstructor
public class PcService {

    private final WorkstationRepository workstationRepository;   // 등록 PC 찾기
    private final RoleRepository roleRepository;                 // 지금 직급 찾기

    // PC 전체 목록 보기
    public List<PcResponse> findAll(Long employeeId) {
        // 1. 팀장이 아니면 거절
        checkLeader(employeeId);

        // 2. 이름 순서로 찾아서, 화면에 보낼 값만 골라 담기
        return workstationRepository.findAllByOrderByDeviceName().stream()   // PC를 한 줄씩 꺼내기
                .map(pc -> new PcResponse(pc.getDeviceName(), pc.getStatus(), pc.getCreatedAt()))   // 이름·상태·시각만 담기 (해시는 뺌)
                .toList();                                                   // 다시 목록으로 모으기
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
}