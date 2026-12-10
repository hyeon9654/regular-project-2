package external.transfer;

import external.common.exception.BusinessException;
import external.common.log.RequestInfo;
import external.transfer.dto.LedgerPosting;
import external.transfer.dto.TransferCreateRequest;
import external.transfer.dto.TransferCreateResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.TransactionSystemException;

import java.sql.SQLException;

// 실제 테이블 계약과 인증이 준비된 환경에서만 Bean으로 등록한다.
@Slf4j
@RequiredArgsConstructor
public class TransferExecution {
    private final TransferJournal journal;
    private final LedgerClient client;
    private final TransferRiskCheck riskCheck;

    // DB1 접수 커밋 → AI 사전 검사 → 원장 HTTP 요청 → DB1 결과 커밋 순서다.
    public TransferCreateResponse submit(Long member, TransferCreateRequest request) {
        TransferJournal.Reservation reservation = journal.reserve(member, request);
        if (reservation.completed() != null) return reservation.completed();
        String firstTxNo = null;
        if (!reservation.alreadyPending()) {
            riskCheck.requireApproval(request);
            try {
                firstTxNo = client.post(member, request);
            } catch (BusinessException error) {
                if (error.getErrorCode() instanceof TransferErrorCode reason && reason != TransferErrorCode.RESULT_UNCONFIRMED) {
                    journal.rejectFirstAttempt(request.getRequestNo(), reason);
                }
                throw error;
            }
        }
        // 기존 처리중 요청은 이미 커밋된 결과만 읽는다. FDS나 신규 원장 POST를 다시 호출하지 않는다.
        LedgerPosting posting = client.readPosting(member, request);
        if (firstTxNo != null && !firstTxNo.equals(posting.primary().txNo())) {
            throw new BusinessException(TransferErrorCode.RESULT_UNCONFIRMED);
        }
        try {
            // complete()는 @Transactional이므로 메서드 본문 이후의 커밋 오류도 이 호출에서 발생한다.
            return journal.complete(member, posting);
        } catch (DataAccessException | CannotCreateTransactionException | TransactionSystemException error) {
            // DB2 거래는 이미 성공했다. DB1에 거절을 기록하면 같은 요청으로 결과를 복구할 수 없다.
            log.warn("DB1 거래 완료 반영 실패 requestId={} exception={} cause={} sqlState={}",
                    RequestInfo.getRequestId(), error.getClass().getSimpleName(),
                    error.getMostSpecificCause().getClass().getSimpleName(), findSqlState(error));
            throw new BusinessException(TransferErrorCode.RESULT_UNCONFIRMED);
        }
    }

    private String findSqlState(Throwable error) {
        // JDBC 원문에는 SQL이나 거래 데이터가 포함될 수 있어 상태 코드만 읽는다.
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof SQLException sqlError && sqlError.getSQLState() != null) {
                return sqlError.getSQLState();
            }
        }
        return null;
    }
}
