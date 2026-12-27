package external.incident.explanation;

import external.common.audit.Audit;
import external.common.audit.AuditTarget;
import external.common.exception.BusinessException;
import external.common.exception.CommonErrorCode;
import external.common.exception.ErrorCode;
import external.transfer.LedgerClient;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class ReviewWorkflow {
    private final JdbcTemplate db;
    private final ExplanationStorage storage;
    private final ExplanationAnalysis analysis;
    private final Optional<LedgerClient> ledger;
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private static final String CURRENT_ROLE = """
            SELECT DISTINCT ON (employee_id) employee_id, role FROM public.role
            WHERE valid_from <= (CURRENT_TIMESTAMP AT TIME ZONE 'Asia/Seoul')
            ORDER BY employee_id, valid_from DESC, version DESC
            """;
    private static final String LATEST = """
            JOIN LATERAL (SELECT stage, event_id, case_id, actor_id FROM public.progress WHERE case_id=i.case_id
                          ORDER BY created_at DESC, event_id DESC LIMIT 1) p ON true
            """;
    private static final String DEADLINE_FREEZE = """
            p.stage='동결' AND p.actor_id=(SELECT employee_id FROM public.employee WHERE employee_no='00000001')
            """;
    private static final String REPORT_TABLES = """
            FROM public.report r JOIN public.employee d ON d.employee_id=r.drafted_by
            JOIN public.approver line ON line.report_id=r.report_id AND line.step=2
            JOIN public.employee l ON l.employee_id=line.employee_id
            LEFT JOIN public.approval a ON a.line_id=line.line_id
            """;
    private static final String REPORT_HISTORY_TABLES = REPORT_TABLES + " JOIN public.incident i ON i.case_id=r.case_id";
    private static final String REPORT_ITEM_COLUMNS = """
            r.report_id,r.report_no,r.version,i.case_no,r.status,r.action,d.name,l.name,r.created_at,a.created_at
            """;
    private static final RowMapper<ReportItem> REPORT_ITEM_MAPPER = (r,n) ->
            new ReportItem(r.getLong(1),r.getString(2),r.getInt(3),r.getString(4),r.getString(5),
                    r.getString(6),r.getString(7),r.getString(8),r.getObject(9,LocalDateTime.class),
                    r.getObject(10,LocalDateTime.class));
    private static final String REPORT_COLUMNS = """
            r.report_id,r.report_no,r.version,r.status,r.action,r.opinion,d.name,l.name,a.comment,
            (SELECT v.verdict FROM public.verification v JOIN public.explanation x USING(explanation_id)
             WHERE x.case_id=r.case_id AND v.item='소명 종합' AND v.checked_by=r.drafted_by
             AND x.created_at<=r.created_at
             ORDER BY v.check_id DESC LIMIT 1),
            d.employee_no,l.employee_no,r.created_at,a.created_at
            """;
    private static final RowMapper<Report> REPORT_MAPPER = (r,n) ->
            new Report(r.getLong(1),r.getString(2),r.getInt(3),r.getString(4),r.getString(5),
                    r.getString(6),r.getString(7),r.getString(8),r.getString(9),r.getString(10),
                    r.getString(11),r.getString(12),r.getObject(13,LocalDateTime.class),
                    r.getObject(14,LocalDateTime.class));

    public record Leader(long id, String name) {}
    public record QueueItem(String caseNo, String stage, String progressStage, OffsetDateTime detectedAt,
                            String riskLevel, boolean needsRevision, boolean deadlineFreeze) {}
    public record Report(long id, String number, int version, String status, String action,
                         String opinion, String author, String leader, String comment, String verdict,
                         String authorNo, String leaderNo, LocalDateTime draftedAt, LocalDateTime decidedAt) {}
    public record ReportItem(long id, String number, int version, String caseNo, String status, String action,
                             String author, String leader, LocalDateTime draftedAt, LocalDateTime decidedAt) {}
    public record ReportDetail(ReportItem report, String authorNo, String leaderNo, String opinion, String comment,
                               boolean revisionAvailable, Long resubmissionEventId) {}
    public record Review(long eventId, String stage, String risk, String trade, String amount,
                         LocalDateTime requestedAt, Report report, List<Leader> leaders,
                         ExplanationAnalysis.Summary analysis, boolean resubmissionRequested, Boolean frozen,
                         boolean canRequest, boolean reviewable, boolean canCloseFalsePositive, boolean hadFreeze,
                         boolean deadlineFreeze, LocalDateTime deadline) {}
    public record Draft(long eventId, long leaderId, String action, String opinion, String verdict, String signature) {}
    public record Decision(Boolean approve, String comment, String signature) {}
    private record Incident(long id, long member, long account, long event, String stage, Long explanation,
                            LocalDateTime deadline, String risk, boolean hadFreeze, boolean deadlineFreeze) {}

    private void requireRole(long employee, String expected) {
        if (!db.queryForList("SELECT role FROM (" + CURRENT_ROLE + ") current_staff WHERE employee_id=?",
                String.class, employee).contains(expected)) throw new BusinessException(CommonErrorCode.FORBIDDEN);
    }

    public List<ReportItem> reports(long employee, boolean leader) {
        requireRole(employee, leader ? "팀장" : "사원");
        return db.query("SELECT " + REPORT_ITEM_COLUMNS + REPORT_HISTORY_TABLES + " WHERE "
                + reportOwner(leader) + " ORDER BY r.created_at DESC,r.report_id DESC",
                REPORT_ITEM_MAPPER, employee);
    }

    @Audit("보고서 결재 상세 보기")
    public ReportDetail report(@AuditTarget("보고서") long id, long employee, boolean leader) {
        requireRole(employee, leader ? "팀장" : "사원");
        return db.query("SELECT " + REPORT_ITEM_COLUMNS + """
                        , d.employee_no,l.employee_no,r.opinion,a.comment,
                        r.status='반려' AND i.assignee_id=r.drafted_by AND r.report_id=(
                            SELECT latest.report_id FROM public.report latest WHERE latest.case_id=r.case_id
                            ORDER BY latest.created_at DESC,latest.report_id DESC LIMIT 1
                        ),
                        (SELECT CASE WHEN p.stage IN ('동결유지','반려') THEN p.event_id END
                         FROM public.progress p WHERE p.case_id=r.case_id
                         ORDER BY p.created_at DESC,p.event_id DESC LIMIT 1)
                        """
                        + REPORT_HISTORY_TABLES + " WHERE r.report_id=? AND " + reportOwner(leader),
                (r,n) -> {
                    ReportItem item = REPORT_ITEM_MAPPER.mapRow(r,n);
                    boolean revisionAvailable = !leader && r.getBoolean(15);
                    Long resubmissionEventId = revisionAvailable && "해제".equals(item.action())
                            ? r.getObject(16, Long.class) : null;
                    return new ReportDetail(item, r.getString(11), r.getString(12), r.getString(13),
                            r.getString(14), revisionAvailable, resubmissionEventId);
                }, id, employee)
                .stream().findFirst().orElseThrow(() -> new BusinessException(CommonErrorCode.NOT_FOUND));
    }

    private String reportOwner(boolean leader) {
        return leader ? "line.employee_id=?" : "r.drafted_by=?";
    }

    public List<QueueItem> queue(long employee, boolean leader) {
        requireRole(employee, leader ? "팀장" : "사원");
        String filter = leader ? """
                JOIN public.report r ON r.case_id=i.case_id AND r.status='대기'
                JOIN public.approver l ON l.report_id=r.report_id AND l.step=2
                WHERE l.employee_id=? AND p.stage='상신'
                """ : """
                WHERE i.assignee_id=? OR (i.assignee_id IS NULL AND i.detection_rule IN ('FDS-000','FDS-V2-DEMO')
                    AND p.stage IN ('탐지','소명요청','소명도착','기한초과','동결'))
                """;
        return db.query("SELECT i.case_no, " + ExplanationService.DISPLAY_STAGE + """
                , i.assignee_id, p.stage, i.created_at, i.risk_level,
                  p.stage IN ('동결유지','반려') AND (
                      SELECT status FROM public.report WHERE case_id=i.case_id
                      ORDER BY created_at DESC,report_id DESC LIMIT 1
                  )='반려',
                """ + DEADLINE_FREEZE + """
                FROM public.incident i
                """ + LATEST
                + filter + " ORDER BY p.event_id DESC",
                (r,n) -> new QueueItem(r.getString(1), r.getObject(3)==null ? "미배정" : r.getString(2),
                        r.getString(4), r.getObject(5, LocalDateTime.class).atZone(SEOUL).toOffsetDateTime(),
                        r.getString(6), r.getBoolean(7), r.getBoolean(8)), employee);
    }

    // 사건을 맡은 직원을 감사로그에 남긴다 (이미 맡은 사건이면 실패로 남음)
    @Audit("사건 맡기")
    @Transactional
    public void claim(@AuditTarget("사건") String no, long employee) {
        requireRole(employee, "사원");
        if (db.update("""
                UPDATE public.incident i SET assignee_id=? WHERE case_no=? AND assignee_id IS NULL
                AND detection_rule IN ('FDS-000','FDS-V2-DEMO') AND (SELECT stage FROM public.progress WHERE case_id=i.case_id
                ORDER BY created_at DESC,event_id DESC LIMIT 1) IN ('탐지','소명요청','소명도착','기한초과','동결')
                """, employee, no) != 1) throw conflict();
    }

    private Incident incident(String no, long employee, boolean leader, boolean lock) {
        requireRole(employee, leader ? "팀장" : "사원");
        String access = leader ? """
                EXISTS (SELECT 1 FROM public.report r JOIN public.approver l USING(report_id)
                        WHERE r.case_id=i.case_id AND r.status='대기' AND l.step=2 AND l.employee_id=?)
                """ : "i.assignee_id=?";
        String query = """
                SELECT i.case_id, a.member_id, a.account_id FROM public.incident i
                JOIN public.transfer t USING(request_id) JOIN public.account a USING(account_id)
                WHERE i.case_no=? AND
                """ + access + (lock ? " FOR UPDATE OF i" : "");
        var row = db.query(query, (r,n) -> new long[]{r.getLong(1),r.getLong(2),r.getLong(3)}, no, employee)
                .stream().findFirst().orElseThrow(() -> new BusinessException(CommonErrorCode.NOT_FOUND));
        // 사건 잠금을 획득한 뒤 새 쿼리로 최종 이벤트를 읽는다.
        return db.query("""
                SELECT p.event_id,p.stage,(SELECT explanation_id FROM public.explanation WHERE case_id=p.case_id
                    ORDER BY created_at DESC, explanation_id DESC LIMIT 1) AS explanation_id, i.deadline, i.risk_level,
                    EXISTS (SELECT 1 FROM public.progress f WHERE f.case_id=i.case_id AND f.stage='동결'),
                """ + DEADLINE_FREEZE + """
                FROM public.progress p JOIN public.incident i USING(case_id)
                WHERE p.case_id=? ORDER BY p.created_at DESC,p.event_id DESC LIMIT 1
                """, (r,n) -> new Incident(row[0],row[1],row[2],r.getLong(1),r.getString(2),r.getObject(3,Long.class),
                r.getObject(4,LocalDateTime.class),r.getString(5),r.getBoolean(6),r.getBoolean(7)),
                row[0]).stream().findFirst().orElseThrow(ReviewWorkflow::conflict);
    }

    // 직원·팀장이 어느 사건을 봤는지 감사로그에 남긴다
    @Audit("사건 보기")
    public Review review(@AuditTarget("사건") String no, long employee, boolean leader) {
        Incident i = incident(no, employee, leader, false);
        Report report = latestReport(i.id);
        List<Leader> leaders = leader ? List.of() : db.query("""
                SELECT e.employee_id,e.name FROM public.employee e JOIN (
                """ + CURRENT_ROLE + ") s USING(employee_id) WHERE s.role='팀장' ORDER BY e.employee_id",
                (r,n) -> new Leader(r.getLong(1), r.getString(2)));
        var summary = analysis.latest(i.explanation);
        boolean resubmissionRequested = requiresResubmission(i.stage, report);
        Boolean frozen = accountFrozen(i);
        return db.queryForObject("""
                SELECT i.risk_level,t.request_type,t.amount,t.created_at FROM public.incident i
                JOIN public.transfer t USING(request_id) WHERE i.case_id=?
                """, (r,n) -> new Review(i.event, i.stage, r.getString(1),r.getString(2),r.getString(3),
                r.getObject(4,LocalDateTime.class),report,leaders,summary,resubmissionRequested,frozen,
                !leader && canRequest(i, report), !leader && reviewable(i, report),
                !leader && canCloseFalsePositive(i), i.hadFreeze, i.deadlineFreeze, i.deadline), i.id);
    }

    private Boolean accountFrozen(Incident incident) {
        if (ledger.isEmpty()) return null;
        try {
            return ledger.get().accounts(incident.member).stream()
                    .filter(account -> account.accountId() == incident.account)
                    .findFirst().map(account -> account.frozen()).orElse(null);
        } catch (BusinessException unavailable) {
            return null;
        }
    }

    private boolean requiresResubmission(String stage, Report report) {
        return rejected(stage, report) && "동결유지".equals(report.action);
    }

    private boolean rejected(String stage, Report report) {
        return ("동결유지".equals(stage) || "반려".equals(stage)) && report != null && "반려".equals(report.status);
    }

    private boolean reviewable(Incident i, Report report) {
        return i.explanation != null && ("소명도착".equals(i.stage) || "검토중".equals(i.stage) || rejected(i.stage, report));
    }

    private boolean canRequest(Incident i, Report report) {
        return ("탐지".equals(i.stage) && i.deadline == null)
                || (i.hadFreeze && ("동결".equals(i.stage) || "동결유지".equals(i.stage)
                    || ("재소명요청".equals(i.stage) && i.deadline != null && i.deadline.isBefore(LocalDateTime.now(SEOUL)))))
                || "소명도착".equals(i.stage) || "검토중".equals(i.stage) || rejected(i.stage, report);
    }

    private boolean canCloseFalsePositive(Incident i) {
        return "저위험".equals(i.risk) && "탐지".equals(i.stage) && i.deadline == null && i.explanation == null;
    }

    private Report latestReport(long id) {
        return db.query("SELECT " + REPORT_COLUMNS + REPORT_TABLES
                        + " WHERE r.case_id=? ORDER BY r.created_at DESC,r.report_id DESC LIMIT 1",
                REPORT_MAPPER, id).stream().findFirst().orElse(null);
    }

    private void progress(Incident i, long actor, String stage, LocalDateTime time) {
        db.update("INSERT INTO public.progress(case_id,stage,actor_id,created_at) VALUES (?,?,?,?)",
                i.id,stage,actor,time);
    }

    // 고객에게 소명을 요청한 직원을 감사로그에 남긴다 (재소명 포함)
    @Audit("소명 요청")
    @Transactional
    public void request(@AuditTarget("사건") String no, long employee, long eventId) {
        Incident i = incident(no, employee, false, true);
        if (i.event != eventId || analysis.active(i.explanation) || !canRequest(i, latestReport(i.id)))
            throw conflict();
        LocalDateTime now = LocalDateTime.now(SEOUL);
        db.update("UPDATE public.incident SET deadline=? WHERE case_id=?", now.plusHours(72),i.id);
        boolean resubmission = i.hadFreeze || i.explanation != null;
        if (resubmission) progress(i,employee,"재소명요청",now);
        notifyCustomer(i,"소명요청",(resubmission ? "재소명요청" : "소명서류 요청")+" · "+no);
    }

    @Audit("단순 오탐 처리")
    @Transactional
    public void closeFalsePositive(@AuditTarget("사건") String no, long employee, long eventId) {
        Incident i = incident(no, employee, false, true);
        if (i.event != eventId || !canCloseFalsePositive(i)) throw conflict();
        progress(i,employee,"오탐종결",LocalDateTime.now(SEOUL));
        notifyCustomer(i,"결과","단순 오탐 처리 · "+no);
    }

    @Transactional
    public void retryAnalysis(String no, long employee, long eventId) {
        Incident i = incident(no, employee, false, true);
        Report prior = latestReport(i.id);
        if (i.event != eventId || !reviewable(i, prior) || requiresResubmission(i.stage, prior)) throw conflict();
        var previous = analysis.latest(i.explanation);
        if (previous != null && !"FAILED".equals(previous.status())) throw conflict();
        analysis.retry(i.explanation);
    }

    private void notifyCustomer(Incident i, String type, String title) {
        db.update("INSERT INTO public.notification(member_id,type,title) VALUES (?,?,?)",i.member,type,title);
    }

    // 보고서를 올린 직원을 감사로그에 남긴다
    @Audit("보고서 올리기")
    @Transactional
    public void submit(@AuditTarget("사건") String no, long employee, Draft draft) {
        Incident i = incident(no, employee, false, true);
        Report prior = latestReport(i.id);
        if (i.event != draft.eventId || !reviewable(i, prior))
            throw conflict();
        requireRole(draft.leaderId,"팀장");
        if (employee == draft.leaderId || draft.action == null || draft.verdict == null
                || !Set.of("해제","동결유지").contains(draft.action)
                || !Set.of("일치","불일치","확인불가").contains(draft.verdict)) throw invalid();
        String opinion = text(draft.opinion);
        boolean reopeningApprovedFreeze = i.hadFreeze && "소명도착".equals(i.stage)
                && prior != null && "승인".equals(prior.status) && "동결유지".equals(prior.action);
        if (analysis.active(i.explanation) || requiresResubmission(i.stage, prior)
                || (prior != null && !"반려".equals(prior.status) && !reopeningApprovedFreeze)) throw conflict();
        LocalDateTime now = LocalDateTime.now(SEOUL);
        String number = prior == null ? "RP-" + now.toLocalDate().toString().replace("-","") + "-" + i.id : prior.number;
        String key = storage.saveSignature(draft.signature);
        db.update("""
                INSERT INTO public.verification(explanation_id,item,verdict,checked_by) VALUES (?,'소명 종합',?,?)
                """, i.explanation,draft.verdict,employee);
        Long id = db.queryForObject("""
                INSERT INTO public.report(report_no,case_id,version,supersedes_id,status,action,opinion,
                    drafted_by,signature_key,created_at) VALUES (?,?,?,?,'대기',?,?,?,?,?) RETURNING report_id
                """,Long.class,number,i.id,prior==null ? 1 : prior.version+1,prior==null ? null : prior.id,
                draft.action,opinion,employee,key,now);
        db.update("INSERT INTO public.approver(report_id,step,employee_id) VALUES (?,1,?),(?,2,?)",
                id,employee,id,draft.leaderId);
        progress(i,employee,"상신",now);
    }

    // 결재한 팀장을 감사로그에 남긴다 (승인·반려 내용은 approval 표에 있음)
    @Audit("보고서 결재")
    @Transactional
    public void decide(@AuditTarget("사건") String no, long employee, long reportId, Decision decision) {
        Incident i = incident(no,employee,true,true);
        if (!"상신".equals(i.stage)) throw conflict();
        Report report = latestReport(i.id);
        if (report == null || report.id != reportId || !"대기".equals(report.status)) throw conflict();
        if (decision.approve == null) throw invalid();
        String comment = decision.approve ? decision.comment : text(decision.comment);
        LocalDateTime now = LocalDateTime.now(SEOUL);
        String signature = storage.saveSignature(decision.signature);
        if (db.update("""
                INSERT INTO public.approval(line_id,decision,comment,signature_key,created_at)
                SELECT l.line_id,?,?,?,? FROM public.approver l JOIN public.report r USING(report_id)
                WHERE l.report_id=? AND l.step=2 AND l.employee_id=? AND r.drafted_by<>?
                """,decision.approve,comment,signature,now,reportId,employee,employee)!=1) throw conflict();
        if (db.update("UPDATE public.report SET status=? WHERE report_id=? AND status='대기'",
                decision.approve ? "승인" : "반려",reportId)!=1) throw conflict();
        if (!decision.approve) {
            progress(i,employee,"동결유지",now);
        } else if ("동결유지".equals(report.action)) {
            progress(i,employee,"동결유지",now);
            notifyCustomer(i,"결과","동결 유지 승인 · "+no);
        } else if (!i.hadFreeze) {
            progress(i,employee,"홀딩해제",now);
            notifyCustomer(i,"결과","거래 보류 해제 · "+no);
        } else {
            // 실제 계좌 동결은 원장 해제가 성공한 후 진행 이력에 기록한다.
            notifyCustomer(i,"결과","해제 승인 · 처리 대기 · "+no);
        }
    }

    private static String text(String value) {
        if (value==null || value.isBlank() || value.length()>4000) throw invalid();
        return value.strip();
    }

    private static BusinessException invalid() { return new BusinessException(CommonErrorCode.INVALID_INPUT); }
    private static BusinessException conflict() { return new BusinessException(WorkflowError.STALE_REVIEW); }

    @Getter @RequiredArgsConstructor
    enum WorkflowError implements ErrorCode {
        STALE_REVIEW(HttpStatus.CONFLICT,"사건 상태가 변경되었거나 처리할 수 없습니다. 새로고침해 주세요."),
        AI_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE,"현재 서류 분석을 요청할 수 없습니다.");
        private final HttpStatus status;
        private final String message;
    }
}
