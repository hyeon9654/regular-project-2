package com.bank.external.incident;

import com.bank.external.common.exception.BusinessException;
import com.bank.external.common.exception.CommonErrorCode;
import com.bank.external.incident.dto.IncidentReadResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
public class IncidentService {
    private final IncidentRepository incidentRepository;

    @Transactional(readOnly = true)
    public List<IncidentReadResponse> readList(Long memberId, int page, int size) {
        if (page < 0 || size < 1 || size > 100) {
            throw new BusinessException(CommonErrorCode.INVALID_INPUT);
        }
        return incidentRepository.findCustomerIncidents(memberId, size, (long) page * size)
                .stream()
                .map(row -> new IncidentReadResponse(
                        row.getCaseNo(), row.getCreatedAt(), row.getDeadline(), row.getStatus()))
                .toList();
    }
}
