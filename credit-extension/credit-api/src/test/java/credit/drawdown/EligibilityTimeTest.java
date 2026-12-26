package credit.drawdown;

import credit.contract.domain.EligibilityObservation;
import credit.contract.domain.EligibilityObservation.*;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class EligibilityTimeTest {
    private final UUID member=UUID.randomUUID();
    private final Instant now=Instant.parse("2026-12-26T00:00:00Z");
    private EligibilityObservation observation(Instant at,State frozen,State explanation) {
        return new EligibilityObservation(member,State.CLEAR,State.CLEAR,Verification.CURRENT_FOR_THIS_EVALUATION,at,frozen,explanation);
    }
    @Test void sixtySecondsIsAnExclusiveBoundary() {
        assertThat(observation(now.minusSeconds(60).plusNanos(1),State.CLEAR,State.CLEAR).assessFor(member,now)).isEqualTo(Assessment.CLEAR);
        assertThat(observation(now.minusSeconds(60),State.CLEAR,State.CLEAR).assessFor(member,now)).isEqualTo(Assessment.EXPIRED);
        assertThat(observation(now.plusNanos(1),State.CLEAR,State.CLEAR).assessFor(member,now)).isEqualTo(Assessment.UNKNOWN);
    }
    @Test void freezeAndUnresolvedExplanationAreIndependentRestrictions() {
        assertThat(observation(now,State.RESTRICTED,State.CLEAR).assessFor(member,now)).isEqualTo(Assessment.RESTRICTED);
        assertThat(observation(now,State.CLEAR,State.RESTRICTED).assessFor(member,now)).isEqualTo(Assessment.RESTRICTED);
        assertThat(observation(now,State.UNKNOWN,State.CLEAR).assessFor(member,now)).isEqualTo(Assessment.UNKNOWN);
        assertThat(new EligibilityObservation(member,State.CLEAR,State.CLEAR,Verification.CURRENT_FOR_THIS_EVALUATION,now)
                .assessFor(member,now)).isEqualTo(Assessment.UNKNOWN);
    }
}
