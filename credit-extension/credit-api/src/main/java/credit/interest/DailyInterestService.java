package credit.interest;

import java.math.BigDecimal;
import java.time.*;
import java.sql.Date;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/** Same contract lock as drawdown/repayment. Historical close is derived from posted ledger only. */
public final class DailyInterestService {
    private final JdbcTemplate jdbc; private final TransactionTemplate tx; private final Clock clock;
    public DailyInterestService(JdbcTemplate jdbc,TransactionTemplate tx,Clock clock) { this.jdbc=jdbc;this.tx=tx;this.clock=clock; }
    public BigDecimal accrue(UUID contract,LocalDate day) {
        if(day==null || !day.isBefore(LocalDate.now(clock))) throw new IllegalArgumentException("Only closed business days");
        return tx.execute(status->{
            var c=jdbc.queryForMap("SELECT * FROM credit.loan_contract WHERE contract_id=? FOR UPDATE",contract);
            var prior=jdbc.query("SELECT amount FROM credit.daily_interest WHERE contract_id=? AND business_date=?",(rs,i)->rs.getBigDecimal(1),contract,Date.valueOf(day));
            if(!prior.isEmpty()) return prior.get(0);
            BigDecimal principal=jdbc.queryForObject("SELECT coalesce(sum(l.debit-l.credit),0) FROM credit.journal_line l JOIN credit.journal j USING(journal_id) "
                +"WHERE l.ledger_account_id=? AND j.status='POSTED' AND j.occurred_at<?",BigDecimal.class,c.get("principal_ledger_account_id"),
                java.sql.Timestamp.from(day.plusDays(1).atStartOfDay(ZoneId.of("Asia/Seoul")).toInstant()));
            BigDecimal rate=jdbc.queryForObject("SELECT annual_rate FROM credit.contract_rate_history WHERE contract_id=? AND effective_date<=? ORDER BY effective_date DESC LIMIT 1",
                BigDecimal.class,contract,Date.valueOf(day));
            if(day.isAfter(jdbc.queryForObject("SELECT credit.effective_maturity(?::uuid)",Date.class,contract).toLocalDate())) rate=rate.add(new BigDecimal("0.03")).min(new BigDecimal("0.15"));
            BigDecimal amount=InterestCalculation.daily(principal,rate,day);
            return jdbc.queryForObject("SELECT amount FROM credit.record_daily_interest(?::uuid,?::date,?::numeric)",BigDecimal.class,contract,Date.valueOf(day),amount);
        });
    }
}
