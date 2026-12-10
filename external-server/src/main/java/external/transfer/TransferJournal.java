package external.transfer;

import external.common.exception.BusinessException;
import external.transfer.dto.LedgerPosting;
import external.transfer.dto.TransferCreateRequest;
import external.transfer.dto.TransferCreateResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

// 접수와 결과 반영은 각각 독립적으로 커밋한다. 서버2 응답을 기다리는 동안 DB1 트랜잭션을 열어 두지 않는다.
@RequiredArgsConstructor
public class TransferJournal {
    private final JdbcTemplate jdbc;
    private final TransferRepository repository;

    record Reservation(TransferCreateResponse completed, boolean maySend) {
    }

    private record Intent(String dispatchStage, String rejection) {
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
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
            jdbc.update("""
                    INSERT INTO transfer_intent(request_no, member_id, deposit_reference, dispatch_stage)
                    VALUES (?, ?, ?, 'NOT_SENT')
                    """, request.getRequestNo(), member, request.getDepositReference());
            return new Reservation(null, true);
        }
        TransferEntity row = repository.findOwnedRequest(request.getRequestNo(), member);
        if (row == null) {
            throw new BusinessException(TransferErrorCode.RESOURCE_NOT_FOUND);
        }
        // 승인 참조도 원 요청의 일부다. transfer와 별도로 승인 참조를 보관하는 로컬 계약이다.
        List<Intent> intents = jdbc.query("""
                SELECT dispatch_stage, rejection FROM transfer_intent WHERE request_no = ? AND member_id = ?
                    AND deposit_reference IS NOT DISTINCT FROM CAST(? AS varchar)
                """, (rs, index) -> new Intent(rs.getString("dispatch_stage"), rs.getString("rejection")),
                request.getRequestNo(), member, request.getDepositReference());
        if (intents.size() != 1 || !row.getAccountId().equals(request.getAccountId())
                || !row.getRequestType().equals(request.getRequestType())
                || row.getAmount().compareTo(request.getAmount()) != 0
                || !Objects.equals(row.getToAccountNo(), request.getToAccountNo())) {
            throw new BusinessException(TransferErrorCode.REQUEST_CONFLICT);
        }
        if ("완료".equals(row.getStatus()) && row.getResultTxNo() != null) {
            return new Reservation(new TransferCreateResponse(row), false);
        }
        Intent intent = intents.get(0);
        if (intent.rejection() != null) {
            throw new BusinessException(TransferErrorCode.valueOf(intent.rejection()));
        }
        if (!"처리중".equals(row.getStatus())) throw new BusinessException(TransferErrorCode.RESULT_UNCONFIRMED);
        // 단계가 NULL인 기존 요청은 전송 여부를 알 수 없으므로 조회만 허용한다.
        return new Reservation(null, "NOT_SENT".equals(intent.dispatchStage()));
    }

    @Transactional
    public boolean recordFdsFailure(String requestNo, TransferErrorCode reason) {
        return jdbc.update("""
                UPDATE transfer_intent SET fds_failure = ?
                WHERE request_no = ? AND dispatch_stage = 'NOT_SENT' AND rejection IS NULL
                """, reason.name(), requestNo) == 1;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean claimDispatch(String requestNo) {
        // 경쟁 요청 중 한 건만 미전송 단계를 바꾼다. 이 트랜잭션의 커밋 이후에만 원장 POST를 시작한다.
        return jdbc.update("""
                UPDATE transfer_intent SET dispatch_stage = 'POSSIBLY_SENT', fds_failure = NULL
                WHERE request_no = ? AND dispatch_stage = 'NOT_SENT' AND attempts = 1 AND rejection IS NULL
                """, requestNo) == 1;
    }

    @Transactional
    public void rejectFirstAttempt(String requestNo, TransferErrorCode reason) {
        // 한 번만 전송했을 때만 이 거절이 최종임을 안다. 앞선 호출이 유실됐으면 확정하지 않는다.
        int confirmed = jdbc.update("""
                UPDATE transfer_intent SET rejection = ?
                WHERE request_no = ? AND dispatch_stage = 'POSSIBLY_SENT'
                    AND attempts = 1 AND rejection IS NULL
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
    public TransferCreateResponse complete(Long member, LedgerPosting posting) {
        LedgerPosting.Entry primary = posting.primary();
        LedgerPosting.Entry recipient = posting.recipient();
        if (recipient == null) {
            copyAccount(primary.account());
            copyEntry(primary);
        } else {
            // 반대 방향 동시 이체가 같은 계좌 사본을 추가하더라도 계좌 ID 순서로 처리한다.
            LedgerPosting.Entry first = primary.account().accountId() < recipient.account().accountId() ? primary : recipient;
            LedgerPosting.Entry second = first == primary ? recipient : primary;
            copyAccount(first.account());
            copyAccount(second.account());
            copyEntry(first);
            copyEntry(second);
        }
        String requestNo = posting.requestNo();
        String txNo = primary.txNo();
        // DB1 결과 확정 시각이다. 재시도는 처리중 행만 갱신하므로 최초 확정 시각을 보존한다.
        jdbc.update("""
                UPDATE transfer SET status = '완료', result_tx_no = ?,
                    processed_at = GREATEST(statement_timestamp()::timestamp, created_at)
                WHERE request_no = ? AND account_id = ? AND status = '처리중' AND result_tx_no IS NULL
                """, txNo, requestNo, primary.account().accountId());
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

    private void copyAccount(LedgerPosting.Account account) {
        jdbc.update("""
                INSERT INTO account(account_id, account_no, member_id, created_at)
                VALUES (?, ?, ?, ?) ON CONFLICT DO NOTHING
                """, account.accountId(), account.accountNo(), account.memberId(), account.createdAt());
        Boolean matches = jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM account WHERE account_id = ? AND account_no = ?
                    AND member_id = ? AND created_at = ?)
                """, Boolean.class, account.accountId(), account.accountNo(), account.memberId(), account.createdAt());
        requireMatchingCopy(matches);
    }

    private void copyEntry(LedgerPosting.Entry entry) {
        jdbc.update("""
                INSERT INTO ledger(entry_id, tx_no, account_id, entry_type, amount, balance_after,
                                   counterparty_account_no, memo, occurred_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT DO NOTHING
                """, entry.entryId(), entry.txNo(), entry.account().accountId(), entry.entryType(), entry.amount(),
                entry.balanceAfter(), entry.counterpartyAccountNo(), entry.memo(), entry.occurredAt());
        // 같은 PK 또는 거래번호가 있더라도 모든 원본 컬럼이 같을 때만 재사용한다.
        Boolean matches = jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM ledger WHERE entry_id = ? AND tx_no = ? AND account_id = ?
                    AND entry_type = ? AND amount = ? AND balance_after = ?
                    AND counterparty_account_no IS NOT DISTINCT FROM CAST(? AS varchar)
                    AND memo IS NOT DISTINCT FROM CAST(? AS varchar) AND occurred_at = ?)
                """, Boolean.class, entry.entryId(), entry.txNo(), entry.account().accountId(), entry.entryType(),
                entry.amount(), entry.balanceAfter(), entry.counterpartyAccountNo(), entry.memo(), entry.occurredAt());
        requireMatchingCopy(matches);
    }

    private void requireMatchingCopy(Boolean matches) {
        if (!Boolean.TRUE.equals(matches)) {
            throw new BusinessException(TransferErrorCode.LEDGER_COPY_MISMATCH);
        }
    }
}
