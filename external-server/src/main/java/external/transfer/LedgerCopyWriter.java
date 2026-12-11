package external.transfer;

import external.common.exception.BusinessException;
import external.transfer.dto.LedgerPosting;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;

@RequiredArgsConstructor
class LedgerCopyWriter {
    private final JdbcTemplate jdbc;
    int copyAccount(LedgerPosting.Account account) {
        int inserted = jdbc.update("""
                INSERT INTO account(account_id, account_no, member_id, created_at)
                VALUES (?, ?, ?, ?) ON CONFLICT DO NOTHING
                """, account.accountId(), account.accountNo(), account.memberId(), account.createdAt());
        Boolean matches = jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM account WHERE account_id = ? AND account_no = ?
                    AND member_id = ? AND created_at = ?)
                """, Boolean.class, account.accountId(), account.accountNo(), account.memberId(), account.createdAt());
        requireMatchingCopy(matches);
        return inserted;
    }

    int copyEntry(LedgerPosting.Entry entry) {
        int inserted = jdbc.update("""
                INSERT INTO ledger(entry_id, tx_no, account_id, entry_type, amount, balance_after,
                                   counterparty_account_no, memo, occurred_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT DO NOTHING
                """, entry.entryId(), entry.txNo(), entry.account().accountId(), entry.entryType(), entry.amount(),
                entry.balanceAfter(), entry.counterpartyAccountNo(), entry.memo(), entry.occurredAt());
        // 같은 PK 또는 거래번호가 있더라도 모든 원본 컬럼이 같을 때만 재사용한다.
        Boolean matches = jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM ledger WHERE entry_id = ? AND tx_no = ? AND account_id = ?
                    AND entry_type = ? AND amount = ? AND balance_after = ?
                    AND counterparty_account_no IS NOT DISTINCT FROM CAST(? AS varchar)
                    AND memo IS NOT DISTINCT FROM CAST(? AS varchar) AND occurred_at = ?)
                """, Boolean.class, entry.entryId(), entry.txNo(), entry.account().accountId(), entry.entryType(),
                entry.amount(), entry.balanceAfter(), entry.counterpartyAccountNo(), entry.memo(), entry.occurredAt());
        requireMatchingCopy(matches);
        return inserted;
    }

    private void requireMatchingCopy(Boolean matches) {
        if (!Boolean.TRUE.equals(matches)) {
            throw new BusinessException(TransferErrorCode.LEDGER_COPY_MISMATCH);
        }
    }
}
