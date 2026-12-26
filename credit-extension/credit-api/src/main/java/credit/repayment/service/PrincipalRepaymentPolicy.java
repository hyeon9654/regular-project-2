package credit.repayment.service;
import java.util.UUID;
/** Explicit future interest-allocation boundary. Missing interest engine is not proof of no debt. */
@FunctionalInterface public interface PrincipalRepaymentPolicy { boolean permits(UUID contract); }
