package internal.ledger;

import internal.ledger.dto.LedgerCopyBounds;
import internal.ledger.dto.LedgerPosting;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class LedgerCopySource {
    private final JdbcTemplate jdbc;
    public LedgerCopyBounds bounds() {
        return jdbc.queryForObject("SELECT COALESCE((SELECT max(account_id) FROM account),0), "
                + "COALESCE((SELECT max(entry_id) FROM ledger),0)",
                (r,n) -> new LedgerCopyBounds(r.getLong(1), r.getLong(2)));
    }
    private LedgerPosting.Account account(ResultSet r) throws SQLException {
        return new LedgerPosting.Account(r.getLong("account_id"), r.getString("account_no"),
                r.getLong("member_id"), r.getObject("account_created_at", LocalDateTime.class));
    }
    public List<LedgerPosting.Account> accounts(long after, long upper, int size) {
        return jdbc.query("SELECT account_id,account_no,member_id,created_at AS account_created_at "
                + "FROM account WHERE account_id > ? AND account_id <= ? ORDER BY account_id LIMIT ?",
                (r,n) -> account(r), after, upper, size);
    }
    public List<LedgerPosting.Entry> entries(long after, long upper, int size) {
        return jdbc.query("""
                SELECT l.entry_id,l.tx_no,l.account_id,l.entry_type,l.amount,l.balance_after,
                       l.counterparty_account_no,l.memo,l.created_at,
                       a.account_no,a.member_id,a.created_at AS account_created_at
                FROM ledger l JOIN account a ON a.account_id=l.account_id
                WHERE l.entry_id > ? AND l.entry_id <= ? ORDER BY l.entry_id LIMIT ?
                """, (r,n) -> new LedgerPosting.Entry(r.getLong("entry_id"),r.getString("tx_no"),account(r),
                        r.getString("entry_type"),r.getBigDecimal("amount"),r.getBigDecimal("balance_after"),
                        r.getString("counterparty_account_no"),r.getString("memo"),
                        r.getObject("created_at",LocalDateTime.class)), after, upper, size);
    }
}
