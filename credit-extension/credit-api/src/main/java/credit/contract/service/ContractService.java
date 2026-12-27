package credit.contract.service;

import credit.contract.domain.*;
import credit.contract.repository.ContractRepository;
import java.time.Clock;
import java.util.UUID;
import org.springframework.transaction.support.TransactionTemplate;

/** Internal application boundary. No Controller exposes this service in PHASE 03-01. */
public final class ContractService {
    private final ContractRepository repository;
    private final TransactionTemplate transactions;
    private final Clock clock;

    public ContractService(ContractRepository repository, TransactionTemplate transactions, Clock clock) {
        this.repository = repository; this.transactions = transactions; this.clock = clock;
    }

    public LoanContract get(UUID id) {
        return repository.findById(id).orElseThrow(() -> new ContractViolation("CONTRACT_NOT_FOUND"));
    }

    public DrawdownEligibility.Decision assessDrawdown(UUID id) {
        // No FDS/delinquency adapter exists: never promote a DB ACTIVE flag to funding authority.
        return DrawdownEligibility.assess(get(id), null, clock);
    }

    public LoanContract changeStatus(UUID id, long expectedVersion, ContractStatus target) {
        return transactions.execute(tx -> {
            LoanContract before = repository.findForUpdate(id)
                    .orElseThrow(() -> new ContractViolation("CONTRACT_NOT_FOUND"));
            if (before.version() != expectedVersion) throw new ContractViolation("CONTRACT_VERSION_CONFLICT");
            before.transitionTo(target, clock.instant()); // Reject impossible transitions first.
            // The structural repository is ready, but application approval/OTP and debt settlement
            // are not. Fail closed instead of providing an activation or closure bypass.
            throw new ContractViolation("CONTRACT_LIFECYCLE_WORKFLOW_NOT_IMPLEMENTED");
        });
    }
}
