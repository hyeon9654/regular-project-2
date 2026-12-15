package external.incident.progress;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;

@Repository
@RequiredArgsConstructor
public class IncidentProgressRepository {
    private final JdbcTemplate jdbcTemplate;

    public void insertDetection(long caseId, LocalDateTime createdAt) {
        insertSystemEvent(caseId, "탐지", createdAt);
    }

    public void insertAutomaticExplanationRequest(long caseId, LocalDateTime createdAt) {
        insertSystemEvent(caseId, "소명요청", createdAt);
    }

    private void insertSystemEvent(long caseId, String stage, LocalDateTime createdAt) {
        jdbcTemplate.update("""
                INSERT INTO public.progress (case_id, stage, actor_id, created_at)
                VALUES (?, ?, NULL, ?)
                """, caseId, stage, createdAt);
    }
}
