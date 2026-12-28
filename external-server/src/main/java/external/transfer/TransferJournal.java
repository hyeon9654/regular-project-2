package external.transfer;

import external.common.exception.BusinessException;
import external.incident.IncidentRepository;
import external.transfer.dto.LedgerPosting;
import external.transfer.dto.TransferCreateRequest;
import external.transfer.dto.TransferCreateResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;

// 접수와 결과 반영은 각각 독립적으로 커밋한다. 서버2 응답을 기다리는 동안 DB1 트랜잭션을 열어 두지 않는다.
@RequiredArgsConstructor
public class TransferJournal {
    private static final String FDS_RELEASED = """
            COALESCE((SELECT p.stage IN (
            """ + IncidentRepository.RELEASED_STAGE + """
            ) FROM public.transfer t JOIN public.incident i USING(request_id)
              JOIN public.progress p USING(case_id)
              WHERE t.request_no = ?
              ORDER BY p.created_at DESC,p.event_id DESC LIMIT 1), false)
            """;

    private final JdbcTemplate jdbc;
    private final TransferRepository repository;

    // attempts는 인증 실패 재입력 시 증가하는 전송 세대다. 금융 원본·requestNo에는 영향을 주지 않는다.
    record Reservation(TransferCreateResponse completed, boolean maySend, long dispatchAttempt) {
        Reservation(TransferCreateResponse completed, boolean maySend) { this(completed, maySend, 1); }
    }

    private record Intent(String dispatchStage, String rejection, String fdsFailure, long attempts) {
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
                SELECT dispatch_stage, rejection, fds_failure, attempts FROM transfer_intent WHERE request_no = ? AND member_id = ?
                    AND deposit_reference IS NOT DISTINCT FROM CAST(? AS varchar)
                """, (rs, index) -> new Intent(rs.getString("dispatch_stage"), rs.getString("rejection"),
                rs.getString("fds_failure"), rs.getLong("attempts")),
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
        if ("NOT_SENT".equals(intent.dispatchStage()) && TransferErrorCode.FDS_HELD.name().equals(intent.fdsFailure())
                && !Boolean.TRUE.equals(jdbc.queryForObject("SELECT " + FDS_RELEASED, Boolean.class, request.getRequestNo()))) {
            throw new BusinessException(TransferErrorCode.FDS_HELD);
        }
        if (!"처리중".equals(row.getStatus())) throw new BusinessException(TransferErrorCode.RESULT_UNCONFIRMED);
        // 단계가 NULL인 기존 요청은 전송 여부를 알 수 없으므로 조회만 허용한다.
        if (intent.attempts() < 1) throw new BusinessException(TransferErrorCode.RESULT_UNCONFIRMED);
        return new Reservation(null, "NOT_SENT".equals(intent.dispatchStage()), intent.attempts());
    }

    @Transactional
    public TransferErrorCode recordFdsFailure(String requestNo, TransferErrorCode reason) {
        return jdbc.queryForList("""
                UPDATE transfer_intent
                SET fds_failure = CASE WHEN fds_failure = 'FDS_HELD' THEN fds_failure ELSE ? END
                WHERE request_no = ? AND dispatch_stage = 'NOT_SENT' AND rejection IS NULL
                RETURNING fds_failure
                """, String.class, reason.name(), requestNo).stream().findFirst()
                .map(TransferErrorCode::valueOf).orElse(null);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean claimDispatch(String requestNo, long dispatchAttempt) {
        return claimDispatch(requestNo, dispatchAttempt, null);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean claimDispatch(String requestNo, long dispatchAttempt, Instant expiresAt) {
        OffsetDateTime deadline = expiresAt == null ? null : expiresAt.atOffset(ZoneOffset.UTC);
        // 경쟁 요청 중 한 건만 미전송 단계를 바꾼다. 이 트랜잭션의 커밋 이후에만 원장 POST를 시작한다.
        int claimed = jdbc.update("""
                UPDATE transfer_intent SET dispatch_stage = 'POSSIBLY_SENT', fds_failure = NULL
                WHERE request_no = ? AND dispatch_stage = 'NOT_SENT' AND attempts = ? AND rejection IS NULL
                  AND (CAST(? AS timestamptz) IS NULL OR clock_timestamp() < CAST(? AS timestamptz))
                  AND (fds_failure IS DISTINCT FROM 'FDS_HELD' OR
                """ + FDS_RELEASED + ")", requestNo, dispatchAttempt, deadline, deadline, requestNo);
        if (claimed == 0 && Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM transfer_intent
                               WHERE request_no = ? AND dispatch_stage = 'NOT_SENT' AND fds_failure = 'FDS_HELD')
                """, Boolean.class, requestNo))) {
            throw new BusinessException(TransferErrorCode.FDS_HELD);
        }
        if (claimed == 0 && deadline != null && Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM transfer_intent WHERE request_no = ?
                    AND dispatch_stage = 'NOT_SENT' AND attempts = ? AND rejection IS NULL
                    AND clock_timestamp() >= CAST(? AS timestamptz))
                """, Boolean.class, requestNo, dispatchAttempt, deadline))) {
            throw new BusinessException(TransferErrorCode.FDS_PENDING);
        }
        return claimed == 1;
    }

    @Transactional
    public void rejectFirstAttempt(String requestNo, long dispatchAttempt, TransferErrorCode reason) {
        // 현재 전송 세대의 유일한 승자만 거절을 확정한다. 앞선 응답이 유실됐으면 호출되지 않는다.
        int confirmed = jdbc.update("""
                UPDATE transfer_intent SET rejection = ?
                WHERE request_no = ? AND dispatch_stage = 'POSSIBLY_SENT'
                    AND attempts = ? AND rejection IS NULL
                """, reason.name(), requestNo, dispatchAttempt);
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

    // 비밀번호 확인만 남은 요청 : 은행에 보낸 적이 없고 , 확정된 거절도 이상거래 보류도 사건도 없다.
    private static final String WAITING_FOR_PASSWORD = """
             i.dispatch_stage = 'NOT_SENT' AND i.rejection IS NULL AND i.fds_failure IS DISTINCT FROM 'FDS_HELD'
             AND NOT EXISTS (SELECT 1 FROM public.incident c WHERE c.request_id = t.request_id)
            """;

    // 처리중 요청에 고객이 할 수 있는 일 : PASSWORD 비밀번호 확인·취소 , RESUME 이상거래가 해제돼 이어서 진행 , REVIEW 이상거래 확인 대기 , CHECK 은행 결과 조회
    @Transactional(readOnly = true)
    public String nextAction(Long member, String requestNo) {
        return jdbc.queryForList("""
                SELECT CASE WHEN
                """ + WAITING_FOR_PASSWORD + """
                    THEN 'PASSWORD'
                    WHEN i.dispatch_stage = 'NOT_SENT' AND i.rejection IS NULL AND
                """ + FDS_RELEASED + """
                    THEN 'RESUME'
                    WHEN i.dispatch_stage = 'NOT_SENT' AND i.rejection IS NULL THEN 'REVIEW' ELSE 'CHECK' END
                FROM public.transfer t JOIN public.account a USING (account_id) LEFT JOIN public.transfer_intent i USING (request_no)
                WHERE t.request_no = ? AND a.member_id = ? AND t.status = '처리중'
                """, String.class, requestNo, requestNo, member).stream().findFirst().orElse(null);
    }

    // 접수할 때 저장한 원래 요청이다. 비밀번호는 저장하지 않으므로 비어 있다.
    @Transactional(readOnly = true)
    public TransferCreateRequest original(Long member, String requestNo) {
        return jdbc.query("""
                SELECT t.account_id, t.request_type, t.amount, t.to_account_no, i.deposit_reference
                FROM public.transfer t JOIN public.account a USING (account_id) JOIN public.transfer_intent i USING (request_no)
                WHERE t.request_no = ? AND a.member_id = ? AND i.member_id = a.member_id
                """, (row, index) -> {
            TransferCreateRequest request = new TransferCreateRequest();
            request.setRequestNo(requestNo);
            request.setAccountId(row.getLong("account_id"));
            request.setRequestType(row.getString("request_type"));
            request.setAmount(row.getBigDecimal("amount"));
            request.setToAccountNo(row.getString("to_account_no"));
            request.setDepositReference(row.getString("deposit_reference"));
            return request;
        }, requestNo, member).stream().findFirst()
                .orElseThrow(() -> new BusinessException(TransferErrorCode.RESOURCE_NOT_FOUND));
    }

    // 은행에 보내지 않은 것이 확실한 요청만 거절로 끝낸다. 하나라도 어긋나면 예외로 되돌린다.
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void closeWaiting(String requestNo, TransferErrorCode reason) {
        // 1. 전송 권한을 얻는 claimDispatch와 같은 행을 바꾼다. 둘 중 하나만 성공한다.
        int marked = jdbc.update("""
                UPDATE public.transfer_intent SET rejection = ?
                WHERE request_no = ? AND dispatch_stage = 'NOT_SENT' AND rejection IS NULL
                  AND fds_failure IS DISTINCT FROM 'FDS_HELD'
                """, reason.name(), requestNo);
        if (marked != 1) throw new BusinessException(TransferErrorCode.CANCEL_NOT_ALLOWED);
        // 2. 이상거래 사건 등록과 같은 행을 잠근 뒤 새 조회로 사건이 없는지 확인한다.
        int locked = jdbc.queryForList("SELECT request_id FROM public.transfer WHERE request_no = ? AND status = '처리중' "
                + "AND result_tx_no IS NULL FOR UPDATE", Long.class, requestNo).size();
        int closed = locked != 1 ? 0 : jdbc.update("""
                UPDATE public.transfer t SET status = '거절',
                    processed_at = GREATEST(statement_timestamp()::timestamp, created_at)
                WHERE t.request_no = ? AND t.status = '처리중' AND t.result_tx_no IS NULL
                  AND NOT EXISTS (SELECT 1 FROM public.incident c WHERE c.request_id = t.request_id)
                """, requestNo);
        if (closed != 1) throw new BusinessException(TransferErrorCode.CANCEL_NOT_ALLOWED);
    }

    // 비밀번호 확인을 기다린 지 정해진 시간이 지난 요청번호
    @Transactional(readOnly = true)
    public List<String> waitingLongerThan(long minutes, int limit) {
        return jdbc.queryForList("""
                SELECT t.request_no FROM public.transfer_intent i JOIN public.transfer t USING (request_no)
                WHERE t.status = '처리중' AND t.result_tx_no IS NULL
                  AND t.created_at < LOCALTIMESTAMP - make_interval(mins => CAST(? AS integer)) AND
                """ + WAITING_FOR_PASSWORD + " ORDER BY t.created_at LIMIT ?", String.class, minutes, limit);
    }

    // 아직 끝나지 않은 요청 수. 비밀번호가 틀려 은행이 실행 전에 돌려보낸 요청( attempts > 1 )은 돈이 움직일 수 없어 세지 않는다.
    @Transactional(readOnly = true)
    public long countUnsettled(Long member) {
        Long count = jdbc.queryForObject("""
                SELECT count(*) FROM public.transfer t JOIN public.account a USING (account_id)
                LEFT JOIN public.transfer_intent i USING (request_no)
                WHERE a.member_id = ? AND t.status = '처리중'
                  AND NOT COALESCE(i.attempts > 1 AND i.fds_failure IS NULL AND
                """ + WAITING_FOR_PASSWORD + ", false)", Long.class, member);
        return count == null ? 0 : count;
    }

    // claimDispatch의 유일한 승자가 DB2의 명시적인 '원장 쓰기 전 인증 실패'를 받은 경우에만 호출한다.
    // 네트워크 오류·응답 유실·기존 POSSIBLY_SENT 복구 경로에서는 절대로 호출하지 않는다.
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean releaseAuthenticationFailure(String requestNo, long dispatchAttempt) {
        return jdbc.update("""
                UPDATE transfer_intent i SET dispatch_stage = 'NOT_SENT', attempts = attempts + 1
                WHERE i.request_no = ? AND i.dispatch_stage = 'POSSIBLY_SENT'
                  AND i.attempts = ? AND i.attempts < 9223372036854775807 AND i.rejection IS NULL
                  AND EXISTS (SELECT 1 FROM transfer t WHERE t.request_no = i.request_no
                              AND t.status = '처리중' AND t.result_tx_no IS NULL)
                """, requestNo, dispatchAttempt) == 1;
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
        new LedgerCopyWriter(jdbc).copyAccount(account);
    }

    private void copyEntry(LedgerPosting.Entry entry) {
        new LedgerCopyWriter(jdbc).copyEntry(entry);
    }
}
