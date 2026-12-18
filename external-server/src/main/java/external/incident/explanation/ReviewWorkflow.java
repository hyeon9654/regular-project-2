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
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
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
    private final RestrictionDispatch restrictions;
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private static final String CURRENT_ROLE = """
            SELECT DISTINCT ON (employee_id) employee_id, role FROM public.role
            WHERE valid_from <= (CURRENT_TIMESTAMP AT TIME ZONE 'Asia/Seoul')
            ORDER BY employee_id, valid_from DESC, version DESC
            """;
    private static final String LATEST = """
            JOIN LATERAL (SELECT stage, event_id, case_id FROM public.progress WHERE case_id=i.case_id
                          ORDER BY created_at DESC, event_id DESC LIMIT 1) p ON true
            """;

    public record Leader(long id, String name) {}
    public record QueueItem(String caseNo, String stage) {}
    public record Report(long id, String number, int version, String status, String action,
                         String opinion, String author, String leader, String comment, String verdict) {}
    public record Review(long eventId, String stage, String risk, String trade, String amount,
                         LocalDateTime requestedAt, Report report, List<Leader> leaders,
                         ExplanationAnalysis.Summary analysis, boolean resubmissionRequested, Boolean frozen) {}
    public record Draft(long eventId, long leaderId, String action, String opinion, String verdict, String signature) {}
    public record Decision(Boolean approve, String comment, String signature) {}
    private record Incident(long id, long member, long account, long event, String stage, Long explanation) {}

    private void requireRole(long employee, String expected) {
        if (!db.queryForList("SELECT role FROM (" + CURRENT_ROLE + ") current_staff WHERE employee_id=?",
                String.class, employee).contains(expected)) throw new BusinessException(CommonErrorCode.FORBIDDEN);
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
        return db.query("SELECT i.case_no, " + ExplanationService.DISPLAY_STAGE + ", i.assignee_id FROM public.incident i " + LATEST
                + filter + " ORDER BY p.event_id DESC",
                (r,n) -> new QueueItem(r.getString(1), r.getObject(3)==null ? "미배정" : r.getString(2)), employee);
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
                    ORDER BY created_at DESC, explanation_id DESC LIMIT 1) AS explanation_id
                FROM public.progress p WHERE case_id=? ORDER BY created_at DESC,event_id DESC LIMIT 1
                """, (r,n) -> new Incident(row[0],row[1],row[2],r.getLong(1),r.getString(2),r.getObject(3,Long.class)),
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
                r.getObject(4,LocalDateTime.class),report,leaders,summary,resubmissionRequested,frozen), i.id);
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
        return "반려".equals(stage) && report != null
                && "반려".equals(report.status) && "동결유지".equals(report.action);
    }

    private Report latestReport(long id) {
        return db.query("""
                SELECT r.report_id,r.report_no,r.version,r.status,r.action,r.opinion,d.name,l.name,a.comment,
                       (SELECT v.verdict FROM public.verification v JOIN public.explanation x USING(explanation_id)
                        WHERE x.case_id=r.case_id AND v.item='소명 종합' AND v.checked_by=r.drafted_by
                        AND x.created_at<=r.created_at ORDER BY v.check_id DESC LIMIT 1)
                FROM public.report r JOIN public.employee d ON d.employee_id=r.drafted_by
                JOIN public.approver line ON line.report_id=r.report_id AND line.step=2
                JOIN public.employee l ON l.employee_id=line.employee_id
                LEFT JOIN public.approval a ON a.line_id=line.line_id
                WHERE r.case_id=? ORDER BY r.created_at DESC,r.report_id DESC LIMIT 1
                """, (r,n) -> new Report(r.getLong(1),r.getString(2),r.getInt(3),r.getString(4),r.getString(5),
                r.getString(6),r.getString(7),r.getString(8),r.getString(9),r.getString(10)),id).stream().findFirst().orElse(null);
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
        if ("기한초과".equals(i.stage) && restrictions.blocksResubmission(i.event)) throw conflict();
        if (i.event != eventId || analysis.active(i.explanation)
                || ("반려".equals(i.stage) && !requiresResubmission(i.stage, latestReport(i.id)))
                || !Set.of("탐지","검토중","동결","소명도착","반려","기한초과").contains(i.stage))
            throw conflict();
        LocalDateTime now = LocalDateTime.now(SEOUL);
        String stage = i.explanation == null ? "소명요청" : "재소명요청";
        db.update("UPDATE public.incident SET deadline=? WHERE case_id=?", now.plusHours(72),i.id);
        progress(i,employee,stage,now);
        notifyCustomer(i,"소명요청",stage+" · "+no);
    }

    @Transactional
    public void retryAnalysis(String no, long employee, long eventId) {
        Incident i = incident(no, employee, false, true);
        if (i.event != eventId || i.explanation == null
                || !Set.of("소명도착","검토중","반려").contains(i.stage)
                || requiresResubmission(i.stage, latestReport(i.id))) throw conflict();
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
        if (i.event != draft.eventId || i.explanation == null || !Set.of("소명도착","검토중","반려").contains(i.stage))
            throw conflict();
        requireRole(draft.leaderId,"팀장");
        if (employee == draft.leaderId || draft.action == null || draft.verdict == null
                || !Set.of("해제","동결유지").contains(draft.action)
                || !Set.of("일치","불일치","확인불가").contains(draft.verdict)) throw invalid();
        String opinion = text(draft.opinion);
        Report prior = latestReport(i.id);
        if (analysis.active(i.explanation) || requiresResubmission(i.stage, prior)
                || (prior != null && !"반려".equals(prior.status))) throw conflict();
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
            progress(i,employee,"반려",now);
        } else if ("동결유지".equals(report.action)) {
            progress(i,employee,"동결유지",now);
            notifyCustomer(i,"결과","동결 유지 승인 · "+no);
        } else {
            // 원장 해제 성공 전에 동결해제/홀딩해제 이력을 생성하지 않는다.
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
