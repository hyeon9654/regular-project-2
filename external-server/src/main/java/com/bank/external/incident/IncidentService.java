package com.bank.external.incident;

import com.bank.external.common.exception.BusinessException;
import com.bank.external.common.exception.CommonErrorCode;
import com.bank.external.incident.dto.IncidentDto;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
public class IncidentService {
    private final IncidentRepository incidentRepository;

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public MockDetectionResult registerMockDetection(String requestNo) {
        Long requestId = incidentRepository.lockTransferRequest(requestNo)
                .orElseThrow(() -> new BusinessException(CommonErrorCode.NOT_FOUND));
        var existingCaseNo = incidentRepository.findExistingCaseNo(requestId);
        if (existingCaseNo.isPresent()) {
            return new MockDetectionResult(existingCaseNo.get(), false);
        }

        String caseNo = "MCK-" + Long.toHexString(requestId);
        incidentRepository.insertMockIncident(caseNo, requestId);
        return new MockDetectionResult(caseNo, true);
    }

    public record MockDetectionResult(String caseNo, boolean created) {
    }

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
