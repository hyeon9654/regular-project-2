package external.transfer.fds;

import org.springframework.jdbc.core.JdbcTemplate;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import javax.sql.DataSource;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** Reads one customer's completed transactions across all accounts and removes every real identifier. */
class ShadowHistory {
    static final int MAX_EVENTS = 2_000;
    static final int QUERY_SECONDS = 2;
    // Any constant works because a job never contains more than one customer.
    private static final long CUSTOMER = 1;
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss.SSSSSSxxx");
    private static final SecureRandom RANDOM = new SecureRandom();

    // DB1 stores wall clock times written in the session time zone. Reading them back through the same
    // zone gives the real instant, whether the server runs in UTC or in Korean time.
    private static final String TARGET = """
            SELECT t.request_id, t.account_id, t.request_type, t.amount, t.to_account_no, a.member_id,
                   t.created_at AS local_time, t.created_at::timestamptz AS created_at,
                   (t.created_at - INTERVAL '90 days')::timestamptz AS since,
                   (SELECT min(o.created_at) FROM public.account o WHERE o.member_id = a.member_id)::timestamptz AS opened
            FROM public.transfer t JOIN public.account a ON a.account_id = t.account_id
            WHERE t.request_no = ? AND t.account_id = ?
            """;
    // One row above the limit shows that older transactions were cut off.
    private static final String HISTORY = """
            SELECT t.account_id, t.request_type, t.amount, t.to_account_no,
                   t.created_at::timestamptz AS created_at, t.processed_at::timestamptz AS processed_at
            FROM public.transfer t JOIN public.account a ON a.account_id = t.account_id
            WHERE a.member_id = ? AND t.request_id <> ? AND t.status = '완료'
              AND t.created_at >= CAST(? AS timestamp) - INTERVAL '90 days'
              AND t.created_at < ? AND t.processed_at < ?
            ORDER BY t.created_at DESC, t.request_id DESC
            LIMIT ?
            """;

    private static final String OWNER = """
            SELECT a.member_id, t.account_id, t.amount, t.to_account_no
            FROM public.transfer t JOIN public.account a ON a.account_id = t.account_id
            WHERE t.request_no = ? AND t.request_type = '이체'
            """;
    private static final long APPROVAL_SECONDS = 300;
    // Ten minutes in the V2 queue, ten minutes since V2 finished, and room for the recovery itself.
    private static final int RECENT_WINDOWS = 6;

    private record Target(long requestId, long memberId, LocalDateTime localTime, OffsetDateTime createdAt,
                          OffsetDateTime since, OffsetDateTime opened, Map<String, Object> request) {
    }

    record Job(Map<String, Object> payload, int events, boolean complete) {
    }

    private final JdbcTemplate jdbc;

    ShadowHistory(DataSource source) {
        // A separate template keeps the short time limit away from the financial queries.
        jdbc = new JdbcTemplate(source);
        jdbc.setQueryTimeout(QUERY_SECONDS);
    }

    /**
     * The account of a job found again after a restart, or null when the job is not from this database.
     * The FDS job ID is a hash of the transfer, so only the same member, account, amount and recipient give it.
     */
    Long ownAccount(String jobId, String requestNo) {
        long window = Instant.now().getEpochSecond() / APPROVAL_SECONDS;
        return jdbc.query(OWNER, (r, n) -> {
            for (int age = 0; age < RECENT_WINDOWS; age++) {
                if (jobId.equals(jobId(window - age, r.getLong("member_id"), r.getLong("account_id"),
                        r.getString("to_account_no"), r.getBigDecimal("amount"), requestNo))) {
                    return r.getLong("account_id");
                }
            }
            return null;
        }, requestNo).stream().filter(Objects::nonNull).findFirst().orElse(null);
    }

    /** The same value as FdsClient.jobId. A contract test compares both. */
    static String jobId(long window, long memberId, long accountId, String recipient, BigDecimal amount, String requestNo) {
        String binding = "transfer-preflight:" + window + ":" + memberId + ":" + accountId + ":" + recipient
                + ":" + amount.stripTrailingZeros().toPlainString() + ":" + requestNo;
        return UUID.nameUUIDFromBytes(binding.getBytes(StandardCharsets.UTF_8)).toString();
    }

    Job load(String jobId, String requestNo, long accountId) {
        Aliases aliases = new Aliases();
        List<Target> targets = jdbc.query(TARGET, (r, n) -> {
            Map<String, Object> request = transaction(r, requestNo, aliases);
            request.put("account_owner_id", CUSTOMER);
            request.put("requested_at", time(r, "created_at"));
            return new Target(r.getLong("request_id"), r.getLong("member_id"),
                    r.getObject("local_time", LocalDateTime.class), r.getObject("created_at", OffsetDateTime.class),
                    r.getObject("since", OffsetDateTime.class), r.getObject("opened", OffsetDateTime.class), request);
        }, requestNo, accountId);
        if (targets.size() != 1) throw new IllegalStateException("Shadow target is not available");
        Target target = targets.get(0);

        List<Map<String, Object>> events = new ArrayList<>(jdbc.query(HISTORY, (r, n) -> {
            Map<String, Object> event = transaction(r, "h" + (n + 1), aliases);
            event.put("status", "완료");
            event.put("created_at", time(r, "created_at"));
            event.put("processed_at", time(r, "processed_at"));
            // DB1 does not store when a row became visible, so the completion time is the closest value.
            event.put("available_at", event.get("processed_at"));
            return event;
        }, target.memberId(), target.requestId(), target.localTime(), target.localTime(), target.localTime(),
                MAX_EVENTS + 1));
        boolean complete = events.size() <= MAX_EVENTS;
        if (!complete) events.remove(events.size() - 1);
        Collections.reverse(events);

        Map<String, Object> history = new LinkedHashMap<>();
        history.put("member_id", CUSTOMER);
        history.put("since", format(target.since()));
        history.put("as_of", format(target.createdAt()));
        history.put("trusted", true);
        history.put("complete", complete);
        history.put("events", events);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("version", 1);
        payload.put("jobId", jobId);
        payload.put("customerSince", format(target.opened()));
        payload.put("request", target.request());
        payload.put("history", history);
        return new Job(payload, events.size(), complete);
    }

    private static Map<String, Object> transaction(ResultSet row, String requestNo, Aliases aliases)
            throws SQLException {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("request_no", requestNo);
        value.put("member_id", CUSTOMER);
        value.put("account_id", aliases.account(row.getLong("account_id")));
        value.put("request_type", row.getString("request_type"));
        value.put("amount", row.getLong("amount"));
        String recipient = row.getString("to_account_no");
        if (recipient != null) value.put("recipient_key", aliases.recipient(recipient));
        return value;
    }

    private static String time(ResultSet row, String column) throws SQLException {
        return format(row.getObject(column, OffsetDateTime.class));
    }

    private static String format(OffsetDateTime value) {
        return TIME.format(value.atZoneSameInstant(SEOUL));
    }

    /** The random key lives for one job only. Equal recipients match inside a job and never across jobs. */
    private static final class Aliases {
        private final Map<Long, Long> accounts = new HashMap<>();
        private final Mac mac;

        Aliases() {
            byte[] key = new byte[32];
            RANDOM.nextBytes(key);
            try {
                mac = Mac.getInstance("HmacSHA256");
                mac.init(new SecretKeySpec(key, "HmacSHA256"));
            } catch (GeneralSecurityException error) {
                throw new IllegalStateException("Recipient aliases are not available");
            }
        }

        long account(long id) {
            return accounts.computeIfAbsent(id, ignored -> accounts.size() + 1L);
        }

        String recipient(String accountNo) {
            byte[] digest = mac.doFinal(accountNo.getBytes(StandardCharsets.UTF_8));
            StringBuilder key = new StringBuilder("cp_");
            for (int i = 0; i < 16; i++) key.append(String.format("%02x", digest[i]));
            return key.toString();
        }
    }
}
