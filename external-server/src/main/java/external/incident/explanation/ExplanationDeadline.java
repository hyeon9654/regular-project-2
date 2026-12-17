package external.incident.explanation;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.ZoneId;

@Service
@RequiredArgsConstructor
class ExplanationDeadline {
    private final JdbcTemplate db;

    private record Case(long id, String no, long member) {}

    @Transactional
    @Scheduled(fixedDelay = 30_000, scheduler = "explanationScheduler")
    public void recordExpiredRequests() {
        LocalDateTime now = LocalDateTime.now(ZoneId.of("Asia/Seoul"));
        var expired = db.query("""
                SELECT i.case_id, i.case_no, a.member_id
                FROM public.incident i JOIN public.transfer t USING (request_id) JOIN public.account a USING (account_id)
                WHERE i.deadline < ? AND (SELECT stage FROM public.progress WHERE case_id=i.case_id
                        ORDER BY created_at DESC, event_id DESC LIMIT 1) IN ('소명요청','재소명요청')
                ORDER BY i.deadline, i.case_id LIMIT 100 FOR UPDATE OF i SKIP LOCKED
                """, (r,n) -> new Case(r.getLong(1), r.getString(2), r.getLong(3)), now);
        for (var incident : expired) {
            // The lock also serializes submission. Read the current event after acquiring it.
            int changed = db.update("""
                    INSERT INTO public.progress(case_id, stage, actor_id, created_at)
                    SELECT ?, '기한초과', NULL, ?
                    WHERE (SELECT stage FROM public.progress WHERE case_id=?
                           ORDER BY created_at DESC, event_id DESC LIMIT 1) IN ('소명요청','재소명요청')
                    """, incident.id, now, incident.id);
            if (changed == 1) db.update("""
                    INSERT INTO public.notification(member_id, type, title) VALUES (?, '결과', ?)
                    """, incident.member, "소명 제출 기한이 지났습니다 · " + incident.no);
        }
    }
}
