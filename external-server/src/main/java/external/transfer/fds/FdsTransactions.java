package external.transfer.fds;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Builds the worker payload from the committed DB1 request and its account history. */
@Repository
public class FdsTransactions {
    private final JdbcTemplate jdbc;

    public FdsTransactions(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record Transaction(long request_id, long account_id, String request_type, long amount,
                              String to_account_no, String created_at, String processed_at, String status) {}
    public record Prediction(String requestNo, Transaction current, List<Transaction> history) {}

    public Prediction load(String requestNo, long accountId) {
        Map<String, String> recipients = new HashMap<>();
        List<Transaction> rows = jdbc.query("""
                WITH target AS (
                    SELECT request_id, account_id, request_type, amount, to_account_no, created_at
                    FROM public.transfer
                    WHERE request_no = ? AND account_id = ? AND status = '처리중'
                ), history AS (
                    SELECT h.* FROM target c JOIN public.transfer h ON h.account_id = c.account_id
                    WHERE h.created_at >= c.created_at - INTERVAL '3 months' AND h.created_at < c.created_at
                    UNION ALL
                    (SELECT h.* FROM target c JOIN public.transfer h ON h.account_id = c.account_id
                    WHERE h.created_at < c.created_at - INTERVAL '3 months'
                    ORDER BY h.created_at DESC, h.request_id DESC LIMIT 1)
                )
                SELECT request_id, account_id, request_type, amount, to_account_no, created_at,
                       NULL::timestamp AS processed_at, '처리중' AS status, true AS is_current
                FROM target
                UNION ALL
                SELECT h.request_id, h.account_id, h.request_type, h.amount, h.to_account_no, h.created_at,
                       CASE WHEN h.processed_at < c.created_at THEN h.processed_at END,
                       CASE WHEN h.processed_at < c.created_at THEN h.status ELSE '처리중' END, false
                FROM target c CROSS JOIN history h
                ORDER BY is_current DESC, created_at, request_id
                """, (r, n) -> {
            String recipient = r.getString("to_account_no");
            // The model only compares recipient equality within one prediction.
            String alias = recipient == null ? null
                    : recipients.computeIfAbsent(recipient, ignored -> "recipient-" + (recipients.size() + 1));
            var processed = r.getObject("processed_at", LocalDateTime.class);
            return new Transaction(r.getLong("request_id"), r.getLong("account_id"), r.getString("request_type"),
                    r.getLong("amount"), alias, r.getObject("created_at", LocalDateTime.class).toString(),
                    processed == null ? null : processed.toString(), r.getString("status"));
        }, requestNo, accountId);
        if (rows.isEmpty()) throw new IllegalStateException("FDS requires a committed pending transaction");
        return new Prediction(requestNo, rows.get(0), new ArrayList<>(rows.subList(1, rows.size())));
    }
}
