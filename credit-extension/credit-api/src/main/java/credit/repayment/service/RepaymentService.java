package credit.repayment.service;

import credit.contract.repository.ContractRepository;
import credit.drawdown.domain.*;
import credit.drawdown.service.*;
import credit.repayment.domain.*;
import credit.repayment.repository.RepaymentRepository;
import java.util.UUID;
import org.slf4j.*;
import org.springframework.dao.DataAccessException;
import org.springframework.transaction.*;
import org.springframework.transaction.support.TransactionTemplate;

/** Internal principal-only test-ledger repayment. Never a public operational repayment API. */
public final class RepaymentService {
    private static final Logger LOG=LoggerFactory.getLogger(RepaymentService.class);
    private final ContractRepository contracts;
    private final RepaymentRepository operations;
    private final TrustedActorProvider actors;
    private final PrincipalRepaymentPolicy policy;
    private final TransactionTemplate tx;
    public RepaymentService(ContractRepository contracts,RepaymentRepository operations,TrustedActorProvider actors,
            PrincipalRepaymentPolicy policy,TransactionTemplate tx) {
        this.contracts=contracts;this.operations=operations;this.actors=actors;this.policy=policy;this.tx=tx;
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }
    public RepaymentResult repay(RepaymentRequest request) {
        String previous=MDC.get("requestId"),trace=previous==null?UUID.randomUUID().toString():previous;
        MDC.put("requestId",trace);
        try {
            UUID actor=actors.currentVerifiedMember();
            if(actor==null)throw new DrawdownViolation(DrawdownError.UNVERIFIED_EXECUTION_CONTEXT);
            RepaymentResult result=tx.execute(status->{
                var reservation=operations.reserve(actor,request);
                var contract=contracts.findForUpdate(request.contractId()).orElseThrow(()->new DrawdownViolation(DrawdownError.CONTRACT_NOT_FOUND));
                if(!actor.equals(contract.memberId()) || !actor.equals(reservation.memberId()))throw new DrawdownViolation(DrawdownError.CONTRACT_OWNER_MISMATCH);
                if(reservation.succeeded())return reservation.originalResult();
                if(!policy.permits(contract.contractId()))throw new DrawdownViolation(DrawdownError.REPAYMENT_CLEARANCE_REQUIRED);
                if(request.amount().compareTo(contract.usedPrincipal())>0)throw new DrawdownViolation(DrawdownError.EXCEEDS_PRINCIPAL);
                return operations.execute(reservation.operationId());
            });
            LOG.info("credit_repayment outcome=success requestId={}",trace);return result;
        } catch(DrawdownViolation e) {
            LOG.info("credit_repayment outcome=rejected code={} requestId={}",e.code(),trace);throw e;
        } catch(DataAccessException|TransactionException e) {
            var error=DrawdownService.classify(e);
            LOG.warn("credit_repayment outcome={} code={} requestId={}",error==DrawdownError.TRANSACTION_OUTCOME_UNKNOWN?"unknown":"failed",error.name(),trace);
            throw new DrawdownViolation(error);
        } finally {if(previous==null)MDC.remove("requestId");else MDC.put("requestId",previous);}
    }
}
