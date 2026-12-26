package credit.contract.domain;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;

/** A prerequisite assessment only: no reservation, posting, funding or distributed atomicity. */
public final class DrawdownEligibility {
    private DrawdownEligibility() { }
    public enum Decision { ELIGIBLE_PREREQUISITES, CONTRACT_NOT_ACTIVE, OUTSIDE_TERM,
        NO_AVAILABLE_LIMIT, RESTRICTION_OR_UNKNOWN }

    public static Decision assess(LoanContract contract, EligibilityObservation observation, Clock clock) {
        if (contract.status() != ContractStatus.ACTIVE) return Decision.CONTRACT_NOT_ACTIVE;
        var now = clock.instant();
        var today = LocalDate.ofInstant(now, ZoneId.of("Asia/Seoul"));
        if (today.isBefore(contract.startDate()) || !today.isBefore(contract.maturityDate()))
            return Decision.OUTSIDE_TERM;
        if (contract.availableLimit().signum() <= 0) return Decision.NO_AVAILABLE_LIMIT;
        if (observation == null || !observation.isClearFor(contract.memberId(), now))
            return Decision.RESTRICTION_OR_UNKNOWN;
        return Decision.ELIGIBLE_PREREQUISITES;
    }
}
