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
        jdbcTemplate.update("""
                INSERT INTO public.progress (case_id, stage, actor_id, created_at)
                VALUES (?, '탐지', NULL, ?)
                """, caseId, createdAt);
    }
}
