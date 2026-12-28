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
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.TransactionSystemException;

import java.sql.SQLException;
import java.time.Instant;

// 실제 테이블 계약과 인증이 준비된 환경에서만 Bean으로 등록한다.
@Slf4j
@RequiredArgsConstructor
public class TransferExecution {
    private final TransferJournal journal;
    private final LedgerClient client;
    private final TransferRiskCheck riskCheck;

    public void preflight(Long member, TransferCreateRequest request) {
        client.requireTransferChannel();
        TransferJournal.Reservation reservation = journal.reserve(member, request);
        if (!reservation.maySend()) {
            throw new BusinessException(TransferErrorCode.RESULT_UNCONFIRMED);
        }
        Instant expiresAt = checkRisk(member, request);
        if (expiresAt == null) throw new BusinessException(TransferErrorCode.RESULT_UNCONFIRMED);
        if (!Instant.now().plusSeconds(15).isBefore(expiresAt)) {
            throw new BusinessException(TransferErrorCode.FDS_PENDING);
        }
    }

    // 앱을 껐다 켜서 원본이 없어도 , 서버에 접수된 원래 요청을 같은 요청번호로 이어 간다.
    // 은행에 보내지 않은 요청은 비밀번호와 이상거래 검사를 다시 거치고 , 보냈을 수 있는 요청은 결과만 조회한다.
    public TransferCreateResponse resume(Long member, String requestNo, String accountPassword) {
        TransferCreateRequest original = journal.original(member, requestNo);
        original.setAccountPassword(accountPassword);
        return submit(member, original);
    }

    public void cancel(String requestNo) {
        journal.closeWaiting(requestNo, TransferErrorCode.AUTH_WAIT_CANCELLED);
    }

    public String nextAction(Long member, String requestNo) {
        return journal.nextAction(member, requestNo);
    }

    public long countUnsettled(Long member) {
        return journal.countUnsettled(member);
    }

    // DB1 접수 커밋 → 이체 FDS 검사 → 전송 권한 커밋 → 원장 HTTP 요청 → DB1 사본 커밋 순서다.
    public TransferCreateResponse submit(Long member, TransferCreateRequest request) {
        TransferJournal.Reservation reservation = journal.reserve(member, request);
        if (reservation.completed() != null) return reservation.completed();
        String firstTxNo = reservation.maySend() ? postIfUnsent(member, request, reservation.dispatchAttempt()) : null;
        // 이미 전송했을 수 있거나 전송 권한을 얻지 못한 요청은 확정 원장만 조회한다.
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

    private String postIfUnsent(Long member, TransferCreateRequest request, long dispatchAttempt) {
        String requestNo = request.getRequestNo();
        if (request.getAccountPassword() == null || !request.getAccountPassword().matches("[0-9]{4}")) {
            throw new BusinessException(TransferErrorCode.ACCOUNT_PASSWORD_REQUIRED);
        }
        boolean transfer = TransferEntity.TRANSFER.equals(request.getRequestType());
        Instant expiresAt = null;
        if (transfer) {
            client.requireTransferChannel();
            expiresAt = checkRisk(member, request);
            if (expiresAt == null) return null;
        }
        try {
            boolean claimed = transfer ? journal.claimDispatch(requestNo, dispatchAttempt, expiresAt)
                    : journal.claimDispatch(requestNo, dispatchAttempt);
            if (!claimed) return null;
        } catch (DataAccessException | TransactionException error) {
            // 커밋 응답까지 확인하지 못했으면 원장으로 금융 요청을 보내지 않는다.
            throw new BusinessException(TransferErrorCode.RESULT_UNCONFIRMED);
        }
        return postClaimed(member, request, dispatchAttempt);
    }

    private Instant checkRisk(Long member, TransferCreateRequest request) {
        String requestNo = request.getRequestNo();
        try {
            return riskCheck.requireApproval(member, request);
        } catch (BusinessException error) {
            if (!(error.getErrorCode() instanceof TransferErrorCode reason)
                    || (reason != TransferErrorCode.FDS_PENDING && reason != TransferErrorCode.FDS_UNAVAILABLE
                        && reason != TransferErrorCode.FDS_HELD)) {
                throw error;
            }
            TransferErrorCode recorded;
            try {
                recorded = journal.recordFdsFailure(requestNo, reason);
            } catch (DataAccessException | TransactionException persistenceError) {
                throw new BusinessException(TransferErrorCode.RESULT_UNCONFIRMED);
            }
            // 다른 호출이 이미 전송 권한을 얻은 경우 확정 원장만 조회한다.
            if (recorded == null) return null;
            throw recorded == reason ? error : new BusinessException(recorded);
        }
    }

    private String postClaimed(Long member, TransferCreateRequest request, long dispatchAttempt) {
        String requestNo = request.getRequestNo();
        try {
            return client.post(member, request);
        } catch (BusinessException error) {
            boolean restrictionBusy = error.getErrorCode() == TransferErrorCode.RESTRICTION_BUSY;
            if (restrictionBusy || error.getErrorCode() instanceof TransferErrorCode reason && isAuthenticationFailure(reason)) {
                try {
                    if (!journal.releaseAuthenticationFailure(requestNo, dispatchAttempt)) {
                        throw new BusinessException(TransferErrorCode.RESULT_UNCONFIRMED);
                    }
                } catch (DataAccessException | TransactionException persistenceError) {
                    throw new BusinessException(TransferErrorCode.RESULT_UNCONFIRMED);
                }
                if (restrictionBusy) throw new BusinessException(TransferErrorCode.RESULT_UNCONFIRMED);
                throw error;
            }
            if (error.getErrorCode() instanceof TransferErrorCode reason && reason != TransferErrorCode.RESULT_UNCONFIRMED) {
                try {
                    journal.rejectFirstAttempt(requestNo, dispatchAttempt, reason);
                } catch (DataAccessException | TransactionException persistenceError) {
                    throw new BusinessException(TransferErrorCode.RESULT_UNCONFIRMED);
                }
            }
            throw error;
        }
    }

    private boolean isAuthenticationFailure(TransferErrorCode reason) {
        return reason == TransferErrorCode.ACCOUNT_PASSWORD_REQUIRED
                || reason == TransferErrorCode.ACCOUNT_PASSWORD_MISMATCH
                || reason == TransferErrorCode.ACCOUNT_PASSWORD_LOCKED
                || reason == TransferErrorCode.ACCOUNT_AUTH_BUSY
                || reason == TransferErrorCode.ACCOUNT_AUTH_UNAVAILABLE;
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
