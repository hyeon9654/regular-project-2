package com.bank.internal.common.audit;

import com.bank.internal.common.repository.AppendOnlyRepository;


public interface AuditLogRepository extends AppendOnlyRepository<AuditLogEntity, Long> {
}
