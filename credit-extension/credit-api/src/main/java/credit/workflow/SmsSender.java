package credit.workflow;

import java.util.UUID;

/** Delivery port only. No SOLAPI adapter is installed. Implementations must not log the code. */
@FunctionalInterface
public interface SmsSender { void send(UUID challenge, String oneTimeCode); }
