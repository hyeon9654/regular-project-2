package credit.contract.domain;

import java.time.Instant;
import java.util.UUID;

/** No adapter to existing Fink systems is installed in this phase. */
public record EligibilityObservation(UUID memberId, State fds, State delinquency,
        Verification verification, Instant observedAt) {
    public enum State { CLEAR, RESTRICTED, UNKNOWN }
    public enum Verification { CURRENT_FOR_THIS_EVALUATION, UNKNOWN }

    public boolean isClearFor(UUID expectedMember, Instant now) {
        // No freshness TTL is invented here. A future trusted adapter must verify freshness.
        // The current service supplies UNKNOWN and never connects to existing Fink systems.
        return expectedMember != null && expectedMember.equals(memberId)
                && fds == State.CLEAR && delinquency == State.CLEAR
                && verification == Verification.CURRENT_FOR_THIS_EVALUATION
                && observedAt != null && !observedAt.isAfter(now);
    }
}
