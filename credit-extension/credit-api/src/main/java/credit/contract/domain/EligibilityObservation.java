package credit.contract.domain;

import java.time.Instant;
import java.time.Duration;
import java.util.UUID;

/** No adapter to existing Fink systems is installed in this phase. */
public record EligibilityObservation(UUID memberId, State fds, State delinquency,
        Verification verification, Instant observedAt, State frozen, State explanation) {
    public enum State { CLEAR, RESTRICTED, UNKNOWN }
    public enum Verification { CURRENT_FOR_THIS_EVALUATION, UNKNOWN }
    public enum Assessment { CLEAR, RESTRICTED, UNKNOWN, EXPIRED }

    /** Missing freeze/explanation fields must not silently become CLEAR. */
    public EligibilityObservation(UUID memberId, State fds, State delinquency,
            Verification verification, Instant observedAt) {
        this(memberId,fds,delinquency,verification,observedAt,State.UNKNOWN,State.UNKNOWN);
    }

    public boolean isClearFor(UUID expectedMember, Instant now) {
        return assessFor(expectedMember,now)==Assessment.CLEAR;
    }

    public Assessment assessFor(UUID expectedMember, Instant now) {
        if (expectedMember==null || !expectedMember.equals(memberId) || now==null || observedAt==null
                || observedAt.isAfter(now) || verification!=Verification.CURRENT_FOR_THIS_EVALUATION
                || fds==null || frozen==null || explanation==null || delinquency==null
                || fds==State.UNKNOWN || frozen==State.UNKNOWN || explanation==State.UNKNOWN || delinquency==State.UNKNOWN)
            return Assessment.UNKNOWN;
        if (fds==State.RESTRICTED || frozen==State.RESTRICTED || explanation==State.RESTRICTED || delinquency==State.RESTRICTED)
            return Assessment.RESTRICTED;
        if (Duration.between(observedAt,now).compareTo(Duration.ofSeconds(60))>=0) return Assessment.EXPIRED;
        return Assessment.CLEAR;
    }
}
