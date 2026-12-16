package external.workstation;

import external.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@RequiredArgsConstructor
public class WorkstationSaver {

    private final WorkstationRepository workstationRepository;      // 등록 PC 찾기·저장

    // 인증서의 이름과 해시로 PC 등록하기
    @Transactional
    public void save(PcCert cert) {
        // 1. 같은 이름의 PC가 있는지 찾기
        WorkstationEntity pc = workstationRepository.findByDeviceName(cert.name()).orElse(null);

        // 2. 없으면 새 줄로 저장하고 끝
        if (pc == null) {
            workstationRepository.save(new WorkstationEntity(cert.name(), cert.hash()));
            return;
        }

        // 3. 이미 등록 상태면 거절
        if (pc.isOn()) {
            throw new BusinessException(WorkstationErrorCode.PC_NAME_USED);   // 409
        }

        // 4. 해지된 PC면 새 인증서로 다시 등록
        pc.useAgain(cert.hash());                                   // save를 안 불러도 DB에 반영됨
    }
}