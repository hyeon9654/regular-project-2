package credit.identity;

import java.time.Instant;
import java.util.Set;

/** No user token/password, no locally invented staff grade. Server1 verifies every request. */
public record FinkIdentity(long subject, Kind kind, boolean mayApprove, Instant expiresAt) {
    public enum Kind { CUSTOMER, STAFF }
    public FinkIdentity {
        if(subject<=0 || kind==null || expiresAt==null || (kind==Kind.CUSTOMER && mayApprove))
            throw new IllegalArgumentException("Invalid trusted identity");
    }
    public Set<String> authorities() {
        return kind==Kind.CUSTOMER?Set.of("CREDIT_CUSTOMER"):
            mayApprove?Set.of("CREDIT_STAFF","CREDIT_APPROVER"):Set.of("CREDIT_STAFF");
    }
}
