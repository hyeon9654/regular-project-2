package com.bank.internal.common.audit;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class AuditLogService {

    private final AuditLogRepository auditLogRepository;

    // Propagation.REQUIRES_NEW -> 업무가 취소돼도 감사로그는 안 지워지게 하는 할때
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void saveLog(AuditLogEntity log){
        auditLogRepository.save(log);
    }
}
