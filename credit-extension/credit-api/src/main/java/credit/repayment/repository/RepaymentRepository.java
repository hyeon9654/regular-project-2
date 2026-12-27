package credit.repayment.repository;

import credit.repayment.domain.*;

import credit.drawdown.domain.*;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Financial DML is confined to privilege-limited DB functions; this class uses the same JDBC transaction. */
public final class RepaymentRepository {
    private final JdbcTemplate jdbc;
    public RepaymentRepository(JdbcTemplate jdbc) { this.jdbc=jdbc; }
    public record Reservation(UUID operationId, UUID memberId, UUID contractId, BigDecimal amount,
                              boolean succeeded, RepaymentResult originalResult) { }

    public Reservation reserve(UUID memberId, RepaymentRequest request) {
        requireTransaction();
        jdbc.execute("SET LOCAL lock_timeout='5s'");
        return jdbc.queryForObject("SELECT * FROM credit.reserve_repayment(?::uuid,?::uuid,?::numeric,?::text)",
                (rs,index) -> {
                    boolean succeeded="SUCCEEDED".equals(rs.getString("status"));
                    return new Reservation(rs.getObject("operation_id",UUID.class),rs.getObject("member_id",UUID.class),
                            rs.getObject("contract_id",UUID.class),rs.getBigDecimal("amount"),
                            succeeded,succeeded ? result(rs) : null);
                },memberId,request.contractId(),request.amount(),request.idempotencyKey());
    }

    public BigDecimal principalBalance(UUID ledgerAccountId) {
        requireTransaction();
        return jdbc.queryForObject("SELECT coalesce(sum(l.debit-l.credit),0) FROM credit.journal_line l "
                +"JOIN credit.journal j USING(journal_id) WHERE l.ledger_account_id=? AND j.status='POSTED'",
                BigDecimal.class,ledgerAccountId);
    }

    public RepaymentResult execute(UUID operationId) {
        requireTransaction();
        return jdbc.queryForObject("SELECT * FROM credit.execute_repayment(?::uuid)",
                (rs,index)->result(rs),operationId);
    }

    private static RepaymentResult result(ResultSet rs) throws SQLException {
        return new RepaymentResult(rs.getObject("operation_id",UUID.class),rs.getObject("journal_id",UUID.class),
                rs.getObject("contract_id",UUID.class),rs.getObject("payout_account_id",UUID.class),
                rs.getBigDecimal("amount"),rs.getBigDecimal("principal_after"),rs.getBigDecimal("available_after"),
                rs.getBigDecimal("deposit_balance_after"),rs.getLong("contract_version_after"),
                rs.getTimestamp("executed_at").toInstant());
    }

    private static void requireTransaction() {
        if (!TransactionSynchronizationManager.isActualTransactionActive())
            throw new DrawdownViolation(DrawdownError.TRANSACTION_REQUIRED);
    }
}
