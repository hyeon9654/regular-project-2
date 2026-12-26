package credit.drawdown.service;

import credit.contract.domain.*;
import credit.contract.repository.ContractRepository;
import credit.drawdown.domain.*;
import credit.drawdown.repository.DrawdownRepository;
import java.sql.SQLException;
import java.time.Clock;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.dao.DataAccessException;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.TransactionSystemException;
import org.springframework.transaction.support.TransactionTemplate;

/** Internal test-ledger engine. No HTTP Controller and no runtime positive auth/FDS provider. */
public final class DrawdownService {
    private static final Logger LOG=LoggerFactory.getLogger(DrawdownService.class);
    private final ContractRepository contracts;
    private final DrawdownRepository operations;
    private final TrustedActorProvider actors;
    private final EligibilityProvider eligibility;
    private final TransactionTemplate transactions;
    private final Clock clock;
    private java.util.function.Function<LoanContract,java.time.LocalDate> maturity=LoanContract::maturityDate;
    public DrawdownService withMaturity(java.util.function.Function<LoanContract,java.time.LocalDate> resolver) { this.maturity=resolver;return this; }

    public DrawdownService(ContractRepository contracts,DrawdownRepository operations,TrustedActorProvider actors,
            EligibilityProvider eligibility,TransactionTemplate transactions,Clock clock) {
        this.contracts=contracts;this.operations=operations;this.actors=actors;this.eligibility=eligibility;
        this.transactions=transactions;this.clock=clock;
        this.transactions.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    public DrawdownResult drawdown(DrawdownRequest request) {
        String previous=MDC.get("requestId");
        String trace=previous==null ? UUID.randomUUID().toString() : previous;
        MDC.put("requestId",trace);
        try {
            UUID actor=actors.currentVerifiedMember();
            if(actor==null) throw new DrawdownViolation(DrawdownError.UNVERIFIED_EXECUTION_CONTEXT);
            DrawdownResult result=transactions.execute(tx -> {
                var reservation=operations.reserve(actor,request); // key lock before contract lock
                if(!actor.equals(reservation.memberId()) || !request.contractId().equals(reservation.contractId()))
                    throw new DrawdownViolation(DrawdownError.CONTRACT_OWNER_MISMATCH);
                LoanContract contract=contracts.findForUpdate(request.contractId())
                        .orElseThrow(()->new DrawdownViolation(DrawdownError.CONTRACT_NOT_FOUND));
                if(!actor.equals(contract.memberId())) throw new DrawdownViolation(DrawdownError.CONTRACT_OWNER_MISMATCH);
                // Original success is a result lookup: do not reapply today's FDS/term/limit rules.
                if(reservation.succeeded()) return reservation.originalResult();
                if(contract.status()!=ContractStatus.ACTIVE) throw new DrawdownViolation(DrawdownError.CONTRACT_NOT_ACTIVE);
                var observation=eligibility.observe(actor,contract.contractId());
                var now=clock.instant(); // after contract lock, not request arrival time
                var at=java.time.LocalDate.ofInstant(now,java.time.ZoneId.of("Asia/Seoul"));
                if(at.isBefore(contract.startDate()) || !at.isBefore(maturity.apply(contract)))
                    throw new DrawdownViolation(DrawdownError.OUTSIDE_CONTRACT_TERM);
                var assessment=observation==null ? EligibilityObservation.Assessment.UNKNOWN : observation.assessFor(actor,now);
                if(assessment==EligibilityObservation.Assessment.UNKNOWN) throw new DrawdownViolation(DrawdownError.ELIGIBILITY_UNKNOWN);
                if(assessment==EligibilityObservation.Assessment.EXPIRED) throw new DrawdownViolation(DrawdownError.ELIGIBILITY_EXPIRED);
                if(assessment==EligibilityObservation.Assessment.RESTRICTED) throw new DrawdownViolation(DrawdownError.ELIGIBILITY_RESTRICTED);
                if(DrawdownEligibility.assess(contract,observation,Clock.fixed(now,clock.getZone()))
                        !=DrawdownEligibility.Decision.ELIGIBLE_PREREQUISITES)
                    throw new DrawdownViolation(DrawdownError.INSUFFICIENT_CREDIT_LIMIT);
                if(request.amount().compareTo(contract.availableLimit())>0)
                    throw new DrawdownViolation(DrawdownError.INSUFFICIENT_CREDIT_LIMIT);
                if(operations.principalBalance(contract.principalLedgerAccountId()).compareTo(contract.usedPrincipal())!=0)
                    throw new DrawdownViolation(DrawdownError.LEDGER_INTEGRITY_FAILURE);
                // DB rechecks all state/time after its account locks and owns all financial DML.
                return operations.execute(reservation.operationId());
            });
            LOG.info("credit_drawdown outcome=success requestId={}",trace);
            return result;
        } catch(DrawdownViolation e) {
            LOG.info("credit_drawdown outcome=rejected code={} requestId={}",e.code(),trace);
            throw e;
        } catch(DataAccessException | TransactionException e) {
            DrawdownError error=classify(e);
            LOG.warn("credit_drawdown outcome={} code={} requestId={}",
                    error==DrawdownError.TRANSACTION_OUTCOME_UNKNOWN ? "unknown" : "failed",error.name(),trace);
            throw new DrawdownViolation(error);
        } finally {
            if(previous==null) MDC.remove("requestId"); else MDC.put("requestId",previous);
        }
    }

    public static DrawdownError classify(RuntimeException error) {
        for(Throwable t=error;t!=null;t=t.getCause()) {
            if(t instanceof SQLException sql) {
                String message=sql.getMessage()==null ? "" : sql.getMessage();
                String firstLine=message.lines().findFirst().orElse("");
                for(DrawdownError code:DrawdownError.values())
                    if(firstLine.equals("ERROR: CREDIT_"+code.name()) || firstLine.equals("CREDIT_"+code.name())) return code;
                if("P0001".equals(sql.getSQLState()) || (sql.getSQLState()!=null && sql.getSQLState().startsWith("23")))
                    return DrawdownError.LEDGER_INTEGRITY_FAILURE;
                if(sql.getSQLState()!=null && sql.getSQLState().startsWith("08"))
                    return DrawdownError.TRANSACTION_OUTCOME_UNKNOWN;
                if("40001".equals(sql.getSQLState()) || "40P01".equals(sql.getSQLState()) || "55P03".equals(sql.getSQLState()))
                    return DrawdownError.TRANSACTION_TEMPORARILY_FAILED;
            }
        }
        return error instanceof TransactionSystemException ? DrawdownError.TRANSACTION_OUTCOME_UNKNOWN
                : DrawdownError.TRANSACTION_TEMPORARILY_FAILED;
    }
}
