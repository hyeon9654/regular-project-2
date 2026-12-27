package credit.drawdown.service;

import credit.contract.domain.EligibilityObservation;
import java.util.UUID;

/** Called inside the financial transaction, after obtaining the contract lock. */
@FunctionalInterface
public interface EligibilityProvider {
    EligibilityObservation observe(UUID memberId, UUID contractId);
}
