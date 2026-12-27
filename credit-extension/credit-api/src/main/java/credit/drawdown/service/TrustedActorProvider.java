package credit.drawdown.service;

import java.util.UUID;

/** Future authentication adapter boundary. Positive implementations exist in tests only. */
@FunctionalInterface
public interface TrustedActorProvider {
    UUID currentVerifiedMember();
}
