package external.incident.involvement;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class IncidentInvolvementRepository {
    private final JdbcTemplate jdbcTemplate;

    public boolean insertTransferResult(long caseId, long requestId) {
        return jdbcTemplate.update("""
                INSERT INTO public.involvement (case_id, entry_id)
                SELECT ?, l.entry_id
                FROM public.transfer t
                JOIN public.ledger l ON l.tx_no = t.result_tx_no
                WHERE t.request_id = ?
                """, caseId, requestId) == 1;
    }
}
