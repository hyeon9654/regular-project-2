package com.bank.external.transfer;

import com.bank.external.transfer.dto.TransferCreateRequest;
import com.bank.external.transfer.dto.TransferCreateResponse;
import lombok.RequiredArgsConstructor;
import com.bank.external.common.exception.BusinessException;
import com.bank.external.transfer.dto.LedgerResult;
import java.util.List;

// 실제 테이블 계약과 인증이 준비된 환경에서만 Bean으로 등록한다.
@RequiredArgsConstructor
public class TransferExecution {
    private final TransferJournal journal;
    private final LedgerClient client;

    public TransferCreateResponse submit(Long member, TransferCreateRequest request) {
        TransferCreateResponse saved = journal.reserve(member, request);
        if (saved != null) return saved;
        // 응답 유실 후에도 동일한 POST를 보낸다. 서버2가 원래 승인 참조까지 대조한다.
        String txNo;
        try {
            txNo = client.post(member, request);
        } catch (BusinessException error) {
            if (error.getErrorCode() instanceof TransferErrorCode reason && reason != TransferErrorCode.RESULT_UNCONFIRMED) {
                journal.rejectFirstAttempt(request.getRequestNo(), reason);
            }
            throw error;
        }
        return journal.complete(member, request.getRequestNo(), txNo);
    }
    public LedgerResult balance(Long member, Long accountId) {
        return client.balance(member, accountId);
    }

    public List<LedgerResult> history(Long member, Long accountId, Long before, int size) {
        return client.history(member, accountId, before, size);
    }
}
