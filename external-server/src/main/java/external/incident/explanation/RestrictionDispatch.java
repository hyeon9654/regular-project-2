package external.incident.explanation;

import external.queue.QueueAnswerException;
import external.incident.explanation.RestrictionQueue.RestrictionCommand;
import external.incident.explanation.RestrictionQueue.RestrictionResult;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

@Service
@Slf4j
class RestrictionDispatch {
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private static final String SYSTEM_REGISTRAR = "00000001";
    private static final String PENDING = """
            FROM public.incident i
            JOIN public.transfer t USING (request_id)
            JOIN public.account a USING (account_id)
            JOIN LATERAL (
                SELECT event_id, stage, created_at FROM public.progress WHERE case_id=i.case_id
                ORDER BY created_at DESC,event_id DESC LIMIT 1
            ) p ON true
            LEFT JOIN LATERAL (
                SELECT report_id,status,action,drafted_by FROM public.report WHERE case_id=i.case_id
                ORDER BY created_at DESC,report_id DESC LIMIT 1
            ) r ON p.stage='상신'
            LEFT JOIN public.approver line ON line.report_id=r.report_id AND line.step=2
            LEFT JOIN public.approval vote ON vote.line_id=line.line_id AND vote.decision
            WHERE (
                (t.request_type IN ('출금','이체') AND NOT EXISTS (
                    SELECT 1 FROM public.progress f WHERE f.case_id=i.case_id AND f.stage='동결'
                ) AND (
                    (p.stage IN ('탐지','소명요청','재소명요청')
                        AND i.deadline >= ? AND i.deadline < (CURRENT_TIMESTAMP AT TIME ZONE 'Asia/Seoul'))
                    OR (p.stage='기한초과' AND p.created_at >= ?)
                )) OR
                (p.stage='상신' AND r.status='승인' AND r.action='해제' AND vote.created_at >= ?)
            )
            """;

    private final JdbcTemplate db;
    private final RestrictionQueue ledger;
    private final TransactionTemplate transaction;
    private final LocalDateTime startAt;
    private long cursor;

    RestrictionDispatch(JdbcTemplate db, RestrictionQueue ledger, PlatformTransactionManager manager,
                        @Value("${fink.ledger.restrictions.start-at:}") String cutoff) {
        this.db = db;
        this.ledger = ledger;
        this.transaction = new TransactionTemplate(manager);
        this.startAt = cutoff.isBlank() ? null : LocalDateTime.parse(cutoff.strip());
    }

    private record Work(long id, String caseNo, long member, long account, String requestNo,
                        long event, boolean freeze, Long report, Long approver,
                        String registeredBy, String approvedBy, boolean hadFreeze) {
        String commandId() {
            long sequence = freeze ? event : report;
            return (freeze ? "EX-" : "RL-") + Long.toString(sequence, 36).toUpperCase(Locale.ROOT);
        }
    }

    private boolean enabled() { return startAt != null; }

    @Scheduled(fixedDelay = 10_000, scheduler = "explanationScheduler")
    public void dispatch() {
        if (!enabled()) return;
        List<Long> candidates = db.queryForList("SELECT i.case_id " + PENDING
                + " AND i.case_id>? ORDER BY i.case_id LIMIT 20", Long.class, startAt, startAt, startAt, cursor);
        if (candidates.isEmpty()) {
            cursor = 0;
            return;
        }
        for (long id : candidates) {
            cursor = id;
            try {
                transaction.executeWithoutResult(status -> dispatchCase(id));
            } catch (QueueAnswerException response) {
                log.warn("원장 제한 처리 대기 caseId={} status={}", id, response.getStatus());
            } catch (RuntimeException failure) {
                log.warn("원장 제한 처리 재시도 caseId={} cause={}", id, failure.getClass().getSimpleName());
            }
        }
    }

    private void dispatchCase(long caseId) {
        // 같은 사건의 재소명·상신·결재 및 다른 서버 인스턴스의 처리와 직렬화한다.
        if (db.queryForList("""
                SELECT case_id FROM public.incident WHERE case_id=? FOR UPDATE SKIP LOCKED
                """, Long.class, caseId).isEmpty()) return;

        var candidate = db.query("""
                SELECT i.case_id,i.case_no,a.member_id,t.account_id,t.request_no,p.event_id,p.stage,
                       r.report_id,line.employee_id,
                       (SELECT employee_no FROM public.employee WHERE employee_id=r.drafted_by),
                       (SELECT employee_no FROM public.employee WHERE employee_id=line.employee_id),
                       EXISTS (SELECT 1 FROM public.progress f WHERE f.case_id=i.case_id AND f.stage='동결')
                """ + PENDING + " AND i.case_id=?", (row, index) -> new Work(row.getLong(1), row.getString(2),
                row.getLong(3), row.getLong(4), row.getString(5), row.getLong(6), !"상신".equals(row.getString(7)),
                row.getObject(8, Long.class), row.getObject(9, Long.class), row.getString(10), row.getString(11),
                row.getBoolean(12)), startAt, startAt, startAt, caseId).stream().findFirst();
        if (candidate.isEmpty()) return;
        Work work = candidate.get();

        Long actor = work.freeze() ? systemRegistrarId() : work.approver();
        if (actor == null) throw new IllegalStateException("원장 조치의 처리자를 확인할 수 없습니다");
        boolean holdOnly = !work.freeze() && !work.hadFreeze();
        RestrictionResult result = work.freeze() ? freeze(work) : holdOnly ? null : release(work);
        String stage = work.freeze() ? "동결" : holdOnly ? "홀딩해제" : "동결해제";
        String title = work.freeze() ? "계좌 동결 · "
                : holdOnly ? "거래 보류 해제 · "
                : Boolean.TRUE.equals(result.accountFrozen()) ? "이 사건의 동결 해제 · 다른 동결 적용 중 · " : "계좌 동결 해제 · ";
        db.update("INSERT INTO public.progress(case_id,stage,actor_id,created_at) VALUES (?,?,?,?)",
                work.id(), stage, actor, LocalDateTime.now(SEOUL));
        db.update("INSERT INTO public.notification(member_id,type,title) VALUES (?,'결과',?)",
                work.member(), title + work.caseNo());
    }

    private Long systemRegistrarId() {
        return db.queryForList("""
                SELECT e.employee_id FROM public.employee e
                WHERE e.employee_no=? AND NOT EXISTS (SELECT 1 FROM public.role r WHERE r.employee_id=e.employee_id)
                """, Long.class, SYSTEM_REGISTRAR).stream().findFirst().orElse(null);
    }

    private RestrictionResult freeze(Work work) {
        RestrictionResult result = ledger.applyRestriction(work.member(), work.commandId(),
                new RestrictionCommand("FREEZE", work.account(), work.caseNo(), work.requestNo(), null, null, null));
        validate(work, result, "동결");
        if (result.restriction().releasesId() != null || !Boolean.TRUE.equals(result.accountFrozen())) {
            throw new IllegalStateException("원장 동결 결과를 확인할 수 없습니다");
        }
        return result;
    }

    private RestrictionResult release(Work work) {
        var replay = ledger.restrictionResult(work.member(), work.commandId());
        Long target = null;
        RestrictionResult result;
        if (replay.isPresent()) {
            result = replay.get();
        } else {
            RestrictionResult active = ledger.activeRestriction(work.member(), work.account(), work.caseNo());
            validate(work, active, "동결");
            if (!Boolean.TRUE.equals(active.accountFrozen())) throw new IllegalStateException("대상 동결이 유효하지 않습니다");
            target = active.restriction().restrictionId();
            result = ledger.applyRestriction(work.member(), work.commandId(), new RestrictionCommand(
                    "RELEASE", work.account(), work.caseNo(), work.requestNo(), target, work.registeredBy(), work.approvedBy()));
        }
        validate(work, result, "해제");
        var row = result.restriction();
        if (!work.commandId().equals(row.recordNo()) || row.releasesId() == null || row.releasesId() <= 0
                || (target != null && !target.equals(row.releasesId()))
                || !Objects.equals(work.registeredBy(), row.registeredBy())
                || !Objects.equals(work.approvedBy(), row.approvedBy())) {
            throw new IllegalStateException("원장 해제 결과를 확인할 수 없습니다");
        }
        return result;
    }

    private void validate(Work work, RestrictionResult result, String action) {
        var row = result == null ? null : result.restriction();
        if (row == null || row.restrictionId() <= 0 || row.appliedAt() == null || result.accountFrozen() == null
                || row.accountId() != work.account() || !work.caseNo().equals(row.caseNo()) || !action.equals(row.action())) {
            throw new IllegalStateException("원장의 계좌 제한 응답이 사건과 일치하지 않습니다");
        }
    }
}
