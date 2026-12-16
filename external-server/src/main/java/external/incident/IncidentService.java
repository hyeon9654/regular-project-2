package external.incident;

import external.common.exception.BusinessException;
import external.common.exception.CommonErrorCode;
import external.incident.dto.IncidentDto;
import external.incident.involvement.IncidentInvolvementRepository;
import external.incident.progress.IncidentProgressRepository;
import external.notification.NotificationService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

@Service
@RequiredArgsConstructor
public class IncidentService {
    private final IncidentRepository incidentRepository;
    private final IncidentProgressRepository incidentProgressRepository;
    private final IncidentInvolvementRepository incidentInvolvementRepository;
    private final NotificationService notificationService;

    // 1. detect가 생성한 가상의 사건 등록 -> 모델 학습후 변경 예정
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public MockDetectionResult registerMockDetection(String requestNo, String riskLevel) { // transfer
        String resolvedRiskLevel = riskLevel == null ? "저위험" : riskLevel;
        if (!"저위험".equals(resolvedRiskLevel) && !"고위험".equals(resolvedRiskLevel)) {
            throw new BusinessException(CommonErrorCode.INVALID_INPUT);
        }// 임의로 저/고위험 구분
        return registerDetection(requestNo, resolvedRiskLevel, "MK", "FDS-000", true);
    }

    @Transactional
    public void registerModelDetection(String requestNo, String modelVersion) {
        registerDetection(requestNo, "저위험", "FD", "FDS:" + modelVersion, false);
    }

    private MockDetectionResult registerDetection(String requestNo, String resolvedRiskLevel,
                                                   String prefix, String rule, boolean linkPostedEntry) {
        var transfer = incidentRepository.lockTransferRequest(requestNo)
                .orElseThrow(() -> new BusinessException(CommonErrorCode.NOT_FOUND));
        Long requestId = transfer.getRequestId();
        var existingCaseNo = incidentRepository.findExistingCaseNo(requestId);
        if (existingCaseNo.isPresent()) {
            return new MockDetectionResult(existingCaseNo.get(), false);
        }

        var registration = incidentRepository.reserveMockCase();
        long caseId = registration.getCaseId();
        long sequence = caseId - 1;
        if (sequence < 0 || sequence > 0xFFFFF) {
            throw new BusinessException(CommonErrorCode.INTERNAL_ERROR);
        }
        var createdAt = registration.getCreatedAt();
        String caseNo = String.format(Locale.ROOT, "%s-%s-%05X",
                prefix, createdAt.format(DateTimeFormatter.BASIC_ISO_DATE), sequence);
        incidentRepository.insertDetection(caseId, caseNo, requestId, rule, resolvedRiskLevel, createdAt);
        incidentProgressRepository.insertDetection(caseId, createdAt);
        if (linkPostedEntry && !incidentInvolvementRepository.insertTransferResult(caseId, requestId)) {
            throw new BusinessException(CommonErrorCode.INVALID_INPUT);
        }
        notificationService.saveNotification(transfer.getMemberId(), "탐지", "이상거래가 탐지되었습니다");
        return new MockDetectionResult(caseNo, true);
    }

    public record MockDetectionResult(String caseNo, boolean created) {
    }

    // 로그인 고객 사건 이력 조회
    @Transactional(readOnly = true)
    public List<IncidentDto> readList(Long memberId, int page, int size) {
        if (page < 0 || size < 1 || size > 100) {
            throw new BusinessException(CommonErrorCode.INVALID_INPUT);
        }
        return incidentRepository.findCustomerIncidents(memberId, size, (long) page * size)
                .stream()
                .map(row -> new IncidentDto(
                        row.getCaseNo(), row.getCreatedAt(), row.getDeadline(), row.getStatus()))
                .toList();
    }
}
