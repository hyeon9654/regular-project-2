package external.incident.explanation;

import external.common.audit.Audit;
import external.common.audit.AuditTarget;
import external.common.exception.BusinessException;
import external.common.exception.CommonErrorCode;
import external.common.exception.ErrorCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

@Service
@RequiredArgsConstructor
public class ExplanationService {
    private static final String RECEIVED = "소명도착";
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    // 원장 해제 이벤트가 도착하기 전에는 보고서 승인과 계좌 해제를 구분한다.
    static final String DISPLAY_STAGE = """
            CASE WHEN p.stage='상신' AND EXISTS (
                SELECT 1 FROM public.report r WHERE r.case_id=p.case_id
                AND r.status='승인' AND r.action='해제'
                AND r.report_id=(SELECT report_id FROM public.report WHERE case_id=p.case_id
                                 ORDER BY created_at DESC,report_id DESC LIMIT 1)
            ) THEN '해제승인·처리대기' ELSE p.stage END
            """;
    private static final String ASSIGNED_EVIDENCE = """
            FROM public.incident i
            JOIN public.explanation x ON x.case_id = i.case_id
            JOIN public.evidence e ON e.explanation_id = x.explanation_id
            WHERE i.case_no = ? AND (i.assignee_id = ? OR EXISTS (
                SELECT 1 FROM public.report r JOIN public.approver l USING(report_id)
                WHERE r.case_id=i.case_id AND r.status='대기' AND l.step=2 AND l.employee_id=?
                  AND (SELECT role FROM public.role WHERE employee_id=l.employee_id
                       AND valid_from <= CURRENT_TIMESTAMP AT TIME ZONE 'Asia/Seoul'
                       ORDER BY valid_from DESC, version DESC LIMIT 1)='팀장'))
            """;
    private final JdbcTemplate jdbc;
    private final ExplanationStorage storage;
    private final ExplanationAnalysis analysis;

    @Transactional
    public Receipt submit(String caseNo, long memberId, String relationship, String narrative,
                          boolean agreed, List<MultipartFile> files) {
        if (!agreed || relationship.isEmpty() || relationship.codePointCount(0, relationship.length()) > 30
                || narrative.isEmpty() || files.isEmpty() || files.size() > 5) {
            throw new BusinessException(CommonErrorCode.INVALID_INPUT);
        }

        Case incident = jdbc.query("""
                SELECT i.case_id, i.deadline
                FROM public.incident i
                JOIN public.transfer t ON t.request_id = i.request_id
                JOIN public.account a ON a.account_id = t.account_id
                WHERE i.case_no = ? AND a.member_id = ?
                FOR UPDATE OF i
                """, (row, number) -> new Case(row.getLong("case_id"),
                row.getObject("deadline", LocalDateTime.class)), caseNo, memberId)
                .stream().findFirst().orElseThrow(() -> new BusinessException(CommonErrorCode.NOT_FOUND));

        LocalDateTime receivedAt = LocalDateTime.now(SEOUL);
        String stage = jdbc.query("""
                SELECT stage FROM public.progress WHERE case_id = ?
                ORDER BY created_at DESC, event_id DESC LIMIT 1
                """, (row, number) -> row.getString("stage"), incident.id())
                .stream().findFirst().orElse("");
        if (!isRequested(stage) || incident.deadline() == null || receivedAt.isAfter(incident.deadline())) {
            throw new BusinessException(SubmissionError.EXPLANATION_UNAVAILABLE);
        }

        Receipt receipt = jdbc.queryForObject("""
                WITH allocated AS (
                    SELECT nextval(pg_get_serial_sequence('public.explanation', 'explanation_id')) AS id
                )
                INSERT INTO public.explanation
                    (explanation_id, explanation_no, case_id, member_id, relationship, narrative, created_at)
                OVERRIDING SYSTEM VALUE
                SELECT id, 'EX-' || to_char(CAST(? AS timestamp), 'YYYYMMDD') || '-' || id,
                       ?, ?, ?, ?, ?
                FROM allocated
                RETURNING explanation_id, explanation_no
                """, (row, number) -> new Receipt(caseNo, row.getString("explanation_no"), RECEIVED,
                receivedAt, row.getLong("explanation_id")),
                receivedAt, incident.id(), memberId, relationship, narrative, receivedAt);

        for (MultipartFile file : files) {
            ExplanationStorage.Evidence evidence = storage.save(file);
            jdbc.update("""
                    INSERT INTO public.evidence (explanation_id, file_name, storage_key)
                    VALUES (?, ?, ?)
                    """, receipt.explanationId(), evidence.name(), evidence.key());
        }
        jdbc.update("""
                INSERT INTO public.progress (case_id, stage, actor_id, created_at)
                VALUES (?, ?, NULL, ?)
                """, incident.id(), RECEIVED, receivedAt);
        analysis.enqueueAfterCommit(receipt.explanationId());
        return receipt;
    }

    public List<CustomerCase> casesForCustomer(long memberId) {
        return readCustomerCases(memberId, null);
    }

    public CustomerCaseDetail caseForCustomer(long memberId, String caseNo) {
        CustomerCase incident = readCustomerCases(memberId, caseNo).stream().findFirst()
                .orElseThrow(() -> new BusinessException(CommonErrorCode.NOT_FOUND));
        DetectedTrade trade = jdbc.query("""
                SELECT t.request_no, t.request_type, t.amount::text AS amount, t.status, t.created_at, a.account_no
                FROM public.incident i
                JOIN public.transfer t ON t.request_id = i.request_id
                JOIN public.account a ON a.account_id = t.account_id
                WHERE i.case_no = ? AND a.member_id = ?
                """, (row, index) -> new DetectedTrade(row.getString("request_no"), row.getString("request_type"),
                row.getString("amount"), row.getString("status"), row.getString("account_no"),
                row.getObject("created_at", LocalDateTime.class)), caseNo, memberId)
                .stream().findFirst().orElseThrow(() -> new BusinessException(CommonErrorCode.NOT_FOUND));
        List<ProgressEvent> history = jdbc.query("""
                SELECT p.stage, p.created_at
                FROM public.progress p
                JOIN public.incident i ON i.case_id = p.case_id
                JOIN public.transfer t ON t.request_id = i.request_id
                JOIN public.account a ON a.account_id = t.account_id
                WHERE i.case_no = ? AND a.member_id = ?
                ORDER BY p.created_at DESC, p.event_id DESC
                """, (row, index) -> new ProgressEvent(row.getString("stage"),
                row.getObject("created_at", LocalDateTime.class)), caseNo, memberId);
        return new CustomerCaseDetail(incident, trade, history);
    }

    private List<CustomerCase> readCustomerCases(long memberId, String caseNo) {
        LocalDateTime now = LocalDateTime.now(SEOUL);
        var rows = jdbc.query("""
                SELECT i.case_no, i.deadline,
                       COALESCE(
                """ + DISPLAY_STAGE + """
                , '진행 이력 없음') AS stage, x.explanation_no, x.explanation_id,
                       (SELECT count(*) FROM public.evidence e WHERE e.explanation_id = x.explanation_id) AS file_count
                FROM public.incident i
                JOIN public.transfer t ON t.request_id = i.request_id
                JOIN public.account a ON a.account_id = t.account_id
                LEFT JOIN LATERAL (
                    SELECT p.stage,p.case_id FROM public.progress p WHERE p.case_id = i.case_id
                    ORDER BY p.created_at DESC, p.event_id DESC LIMIT 1
                ) p ON true
                LEFT JOIN LATERAL (
                    SELECT explanation_id, explanation_no FROM public.explanation WHERE case_id = i.case_id
                    ORDER BY created_at DESC, explanation_id DESC LIMIT 1
                ) x ON true
                WHERE a.member_id = ? AND (CAST(? AS varchar) IS NULL OR i.case_no = ?)
                ORDER BY i.created_at DESC, i.case_id DESC
                """, (row, number) -> {
            var deadline = row.getObject("deadline", LocalDateTime.class);
            var stage = row.getString("stage");
            return new CustomerCaseRow(row.getString("case_no"), stage, deadline,
                    isRequested(stage) && deadline != null && !now.isAfter(deadline),
                    row.getString("explanation_no"), row.getInt("file_count"),
                    row.getObject("explanation_id", Long.class));
        }, memberId, caseNo, caseNo);
        return rows.stream().map(row -> {
            var summary = analysis.latest(row.explanationId());
            return new CustomerCase(row.caseNo(), row.stage(), row.deadline(), row.canSubmit(),
                    row.explanationNo(), row.fileCount(), summary == null ? null : summary.status());
        }).toList();
    }

    static boolean isRequested(String stage) {
        return "탐지".equals(stage) || "재소명요청".equals(stage) || "소명요청".equals(stage);
    }

    public record CustomerCase(String caseNo, String stage, LocalDateTime deadline, boolean canSubmit,
                               String explanationNo, int fileCount, String analysisStatus) {}

    private record CustomerCaseRow(String caseNo, String stage, LocalDateTime deadline, boolean canSubmit,
                                   String explanationNo, int fileCount, Long explanationId) {}

    public record CustomerCaseDetail(CustomerCase incident, DetectedTrade trade, List<ProgressEvent> history) {}

    public record DetectedTrade(String requestNo, String requestType, String amount, String status,
                                String accountNo, LocalDateTime requestedAt) {}

    public record ProgressEvent(String stage, LocalDateTime occurredAt) {}

    // 어느 직원이 어느 사건의 서류를 봤는지 감사로그에 남긴다 (직원 번호는 로그인 토큰에서 꺼냄)
    @Audit("소명 서류 목록 보기")
    public List<ReviewFile> filesForReview(@AuditTarget("사건") String caseNo, long employeeId) {
        return jdbc.query("""
                SELECT e.file_id, e.file_name, x.explanation_no, x.relationship, x.narrative
                """ + ASSIGNED_EVIDENCE + " ORDER BY x.created_at, x.explanation_id, e.file_id",
                (row, number) -> new ReviewFile(row.getLong("file_id"), row.getString("file_name"),
                        row.getString("explanation_no"), row.getString("relationship"), row.getString("narrative")),
                caseNo, employeeId, employeeId);
    }

    public List<ReviewCase> casesForReview(long employeeId) {
        return jdbc.query("""
                SELECT i.case_no, max(x.created_at) AS submitted_at
                FROM public.incident i
                JOIN public.explanation x ON x.case_id = i.case_id
                WHERE i.assignee_id = ?
                GROUP BY i.case_no
                ORDER BY submitted_at DESC, i.case_no DESC
                """, (row, number) -> new ReviewCase(row.getString("case_no"),
                row.getObject("submitted_at", LocalDateTime.class)), employeeId);
    }

    public record ReviewCase(String caseNo, LocalDateTime submittedAt) {}

    // 내려받은 파일 번호를 감사로그에 남긴다 (없는 파일·담당이 아닌 사건은 실패로 남음)
    @Audit("소명 서류 내려받기")
    public Download downloadForReview(String caseNo, long employeeId, @AuditTarget("증빙 파일") long fileId) {
        ExplanationStorage.Evidence file = jdbc.query("""
                SELECT e.file_name, e.storage_key
                """ + ASSIGNED_EVIDENCE + " AND e.file_id = ?",
                (row, number) -> new ExplanationStorage.Evidence(row.getString("file_name"),
                        row.getString("storage_key")), caseNo, employeeId, employeeId, fileId)
                .stream().findFirst().orElseThrow(() -> new BusinessException(CommonErrorCode.NOT_FOUND));
        return new Download(file.name(), storage.read(file.key()));
    }

    public record ReviewFile(long fileId, String fileName, String explanationNo, String relationship,
                             String narrative) {}

    public record Download(String fileName, Resource resource) {}

    public record Receipt(String caseNo, String explanationNo, String stage, LocalDateTime submittedAt,
                          long explanationId) {}

    private record Case(long id, LocalDateTime deadline) {}

    @Getter
    @RequiredArgsConstructor
    enum SubmissionError implements ErrorCode {
        EXPLANATION_UNAVAILABLE(HttpStatus.CONFLICT, "현재 이 사건에 소명서류를 제출할 수 없습니다."),
        EVIDENCE_STORAGE_FAILED(HttpStatus.BAD_GATEWAY, "증빙 서류를 저장하지 못했습니다.");

        private final HttpStatus status;
        private final String message;
    }
}
