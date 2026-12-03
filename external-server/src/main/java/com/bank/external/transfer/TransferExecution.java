package com.bank.external.transfer;

import com.bank.external.transfer.dto.TransferCreateRequest;
import com.bank.external.transfer.dto.TransferCreateResponse;
import lombok.RequiredArgsConstructor;
import com.bank.external.common.exception.BusinessException;

// 실제 테이블 계약과 인증이 준비된 환경에서만 Bean으로 등록한다.
@RequiredArgsConstructor
public class TransferExecution {
    private final TransferJournal journal;
    private final LedgerClient client;

    // DB1 접수 커밋 → 서버2 HTTP 요청 → DB1 결과 커밋 순서다. 응답 유실 시 접수 번호를 재사용한다.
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
}
