package external.incident.explanation;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;
import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
class ExplanationJobInput {
    private final JdbcTemplate db;

    record File(long fileId, String storageKey) {}
    record Trade(String requestType, String amount, String requestedAt, String recipientAccount) {}
    private record Input(String narrative, Trade trade, File file) {}
    record Payload(long explanationId, String narrative, Trade trade, List<File> files) {}

    Payload load(long id) {
        var rows = db.query("""
                SELECT x.narrative, t.request_type, t.amount, t.created_at, t.to_account_no,
                       e.file_id, e.storage_key
                FROM public.explanation x JOIN public.incident i USING (case_id)
                JOIN public.transfer t USING (request_id) JOIN public.evidence e USING (explanation_id)
                WHERE x.explanation_id=? ORDER BY e.file_id
                """, (r,n) -> new Input(r.getString("narrative"),
                new Trade(r.getString("request_type"), r.getBigDecimal("amount").toPlainString(),
                        r.getObject("created_at", LocalDateTime.class).toString(), r.getString("to_account_no")),
                new File(r.getLong("file_id"), r.getString("storage_key"))), id);
        if (rows.isEmpty()) throw new IllegalStateException("No evidence for analysis");

        Input input = rows.get(0);
        return new Payload(id, input.narrative, input.trade, rows.stream().map(Input::file).toList());
    }
}
