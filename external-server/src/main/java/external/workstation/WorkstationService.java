package external.workstation;

import external.workstation.dto.PcStateResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class WorkstationService {

    private final WorkstationRepository workstationRepository;   // 등록 PC 찾기

    // 이 PC의 상태 찾기 (로그인 화면에 보여 줄 값, 에러는 안 던짐)
    public PcStateResponse findState(PcCert cert) {
        // 1. 인증서가 없으면 이름도 알 수 없음
        if (cert == null) {
            return new PcStateResponse(null, "인증서 없음");
        }

        // 2. 인증서 해시로 등록된 PC 찾기
        WorkstationEntity pc = workstationRepository.findByDeviceKeyHash(cert.hash()).orElse(null);
        if (pc == null) {
            return new PcStateResponse(cert.name(), "미등록");    // 인증서는 있지만 표에 없음
        }

        // 3. 표에 있으면 그 줄의 이름과 상태로 답하기
        return new PcStateResponse(pc.getDeviceName(), pc.getStatus());
    }
}