package external.transfer;

import external.common.exception.BusinessException;
import external.transfer.dto.TransferCreateRequest;
import external.transfer.dto.TransferCreateResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

// 접수와 결과 반영은 각각 독립적으로 커밋한다. 서버2 응답을 기다리는 동안 DB1 트랜잭션을 열어 두지 않는다.
@RequiredArgsConstructor
public class TransferJournal {
    private final JdbcTemplate jdbc;
    private final TransferRepository repository;

    record Reservation(TransferCreateResponse completed, boolean alreadyPending) {
    }

    @Transactional
    public Reservation reserve(Long member, TransferCreateRequest request) {
        if (repository.countOwnedAccount(request.getAccountId(), member) != 1) {
            throw new BusinessException(TransferErrorCode.RESOURCE_NOT_FOUND);
        }
        // 요청번호의 UNIQUE 제약으로 첫 접수 한 건만 삽입된다. 이미 있으면 아래에서 원본을 비교한다.
        int inserted = jdbc.update("""
                INSERT INTO transfer(request_no, account_id, request_type, amount, to_account_no, status, created_at)
                VALUES (?, ?, ?, ?, ?, '처리중', CURRENT_TIMESTAMP) ON CONFLICT (request_no) DO NOTHING
                """, request.getRequestNo(), request.getAccountId(), request.getRequestType(),
                request.getAmount(), request.getToAccountNo());
        if (inserted == 1) {
            jdbc.update("INSERT INTO transfer_intent(request_no, member_id, deposit_reference) VALUES (?, ?, ?)",
                    request.getRequestNo(), member, request.getDepositReference());
            return new Reservation(null, false);
        }
        TransferEntity row = repository.findOwnedRequest(request.getRequestNo(), member);
        if (row == null) {
            throw new BusinessException(TransferErrorCode.RESOURCE_NOT_FOUND);
        }
        // 승인 참조도 원 요청의 일부다. transfer와 별도로 승인 참조를 보관하는 로컬 계약이다.
        Long sameIntent = jdbc.queryForObject("""
                SELECT count(*) FROM transfer_intent WHERE request_no = ? AND member_id = ?
                    AND deposit_reference IS NOT DISTINCT FROM CAST(? AS varchar)
                """, Long.class, request.getRequestNo(), member, request.getDepositReference());
        if (sameIntent != 1 || !row.getAccountId().equals(request.getAccountId())
                || !row.getRequestType().equals(request.getRequestType())
                || row.getAmount().compareTo(request.getAmount()) != 0
                || !Objects.equals(row.getToAccountNo(), request.getToAccountNo())) {
            throw new BusinessException(TransferErrorCode.REQUEST_CONFLICT);
        }
        if ("완료".equals(row.getStatus()) && row.getResultTxNo() != null) {
            return new Reservation(new TransferCreateResponse(row), false);
        }
        // 같은 번호의 동시 전송과 확정 거절이 이 행에서 직렬화된다.
        int permitted = jdbc.update("""
                UPDATE transfer_intent SET attempts = attempts + 1
                WHERE request_no = ? AND rejection IS NULL
                """, request.getRequestNo());
        if (permitted == 0) {
            String rejection = jdbc.queryForObject("SELECT rejection FROM transfer_intent WHERE request_no = ?",
                    String.class, request.getRequestNo());
            throw new BusinessException(TransferErrorCode.valueOf(rejection));
        }
        if (!"처리중".equals(row.getStatus())) throw new BusinessException(TransferErrorCode.RESULT_UNCONFIRMED);
        return new Reservation(null, true);
    }

    @Transactional
    public void rejectFirstAttempt(String requestNo, TransferErrorCode reason) {
        // 한 번만 전송했을 때만 이 거절이 최종임을 안다. 앞선 호출이 유실됐으면 확정하지 않는다.
        int confirmed = jdbc.update("""
                UPDATE transfer_intent SET rejection = ?
                WHERE request_no = ? AND attempts = 1 AND rejection IS NULL
                """, reason.name(), requestNo);
        if (confirmed == 0) {
            throw new BusinessException(TransferErrorCode.RESULT_UNCONFIRMED);
        }
        // DB1에서 거절을 확정하는 시각을 상태와 같은 SQL로 기록한다.
        int updated = jdbc.update("""
                UPDATE transfer SET status = '거절',
                    processed_at = GREATEST(statement_timestamp()::timestamp, created_at)
                WHERE request_no = ? AND status = '처리중' AND result_tx_no IS NULL
                """, requestNo);
        if (updated != 1) throw new BusinessException(TransferErrorCode.RESULT_UNCONFIRMED);
    }

    @Transactional
    public TransferCreateResponse complete(Long member, String requestNo, String txNo) {
        // DB1 결과 확정 시각이다. 재시도는 처리중 행만 갱신하므로 최초 확정 시각을 보존한다.
        jdbc.update("""
                UPDATE transfer SET status = '완료', result_tx_no = ?,
                    processed_at = GREATEST(statement_timestamp()::timestamp, created_at)
                WHERE request_no = ? AND status = '처리중' AND result_tx_no IS NULL
                """, txNo, requestNo);
        // 네이티브 UPDATE 직후의 결과는 DB에서 읽는다. JPA 캐시에 남은 '처리중' 값을 반환하지 않는다.
        List<TransferCreateResponse> results = jdbc.query("""
                SELECT t.created_at, t.processed_at FROM transfer t JOIN account a ON a.account_id = t.account_id
                WHERE t.request_no = ? AND a.member_id = ? AND t.status = '완료' AND t.result_tx_no = ?
                """, (row, index) -> new TransferCreateResponse(requestNo, txNo,
                row.getObject("created_at", LocalDateTime.class), row.getObject("processed_at", LocalDateTime.class)),
                requestNo, member, txNo);
        if (results.size() != 1) {
            throw new BusinessException(TransferErrorCode.RESULT_UNCONFIRMED);
        }
        return results.get(0);
    }
}
