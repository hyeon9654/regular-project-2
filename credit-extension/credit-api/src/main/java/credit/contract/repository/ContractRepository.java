package credit.contract.repository;

import credit.contract.domain.ContractStatus;
import credit.contract.domain.ContractViolation;
import credit.contract.domain.LoanContract;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Explicit JDBC, no ORM/DDL. There is deliberately no production create or principal-write method. */
public final class ContractRepository {
    private final JdbcTemplate jdbc;
    public ContractRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public Optional<LoanContract> findById(UUID id) { return find(id, false); }
    public Optional<LoanContract> findForUpdate(UUID id) {
        requireTransaction();
        return find(id, true);
    }

    private Optional<LoanContract> find(UUID id, boolean lock) {
        return jdbc.query("SELECT * FROM credit.loan_contract WHERE contract_id=?" + (lock ? " FOR UPDATE" : ""),
                (rs, index) -> map(rs), id).stream().findFirst();
    }

    /** Caller must own the transaction and validate workflow evidence before persisting a transition. */
    public LoanContract saveTransition(LoanContract before, ContractStatus target, Instant now) {
        requireTransaction();
        LoanContract after = before.transitionTo(target, now);
        int count = jdbc.update("UPDATE credit.loan_contract SET status=?,updated_at=?,version=version+1 "
                        + "WHERE contract_id=? AND version=? AND status=?",
                target.name(), Timestamp.from(after.updatedAt()), before.contractId(), before.version(), before.status().name());
        if (count != 1) throw new ContractViolation("CONTRACT_VERSION_CONFLICT");
        return after;
    }

    private static void requireTransaction() {
        if (!TransactionSynchronizationManager.isActualTransactionActive())
            throw new ContractViolation("CONTRACT_TRANSACTION_REQUIRED");
    }

    private static LoanContract map(ResultSet rs) throws SQLException {
        return new LoanContract(rs.getObject("contract_id", UUID.class), rs.getObject("member_id", UUID.class),
                rs.getObject("principal_ledger_account_id", UUID.class), rs.getBigDecimal("agreed_limit"),
                rs.getBigDecimal("used_principal"), ContractStatus.valueOf(rs.getString("status")),
                rs.getDate("start_date").toLocalDate(), rs.getDate("maturity_date").toLocalDate(),
                rs.getBigDecimal("annual_rate"), rs.getInt("payment_day"), rs.getTimestamp("created_at").toInstant(),
                rs.getTimestamp("updated_at").toInstant(), rs.getLong("version"));
    }
}
