package credit.contract.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.DateTimeException;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;

/** Immutable persisted aggregate. Construction revalidates DB snapshots; it does not approve loans. */
public record LoanContract(UUID contractId, UUID memberId, UUID principalLedgerAccountId,
        BigDecimal agreedLimit, BigDecimal usedPrincipal, ContractStatus status,
        LocalDate startDate, LocalDate maturityDate, BigDecimal annualRate, int paymentDay,
        Instant createdAt, Instant updatedAt, long version) {
    private static final BigDecimal MIN_LIMIT = new BigDecimal("500000");
    private static final BigDecimal MAX_LIMIT = new BigDecimal("30000000");
    private static final BigDecimal LIMIT_STEP = new BigDecimal("100000");

    public LoanContract {
        if (contractId == null || memberId == null || principalLedgerAccountId == null || status == null)
            throw new ContractViolation("CONTRACT_IDENTITY_REQUIRED");
        agreedLimit = Won.nonNegative(agreedLimit);
        usedPrincipal = Won.nonNegative(usedPrincipal);
        if (agreedLimit.compareTo(MIN_LIMIT) < 0 || agreedLimit.compareTo(MAX_LIMIT) > 0)
            throw new ContractViolation("LIMIT_OUT_OF_RANGE");
        if (agreedLimit.remainder(LIMIT_STEP).signum() != 0)
            throw new ContractViolation("INVALID_LIMIT_STEP");
        if (usedPrincipal.compareTo(agreedLimit) > 0) throw new ContractViolation("PRINCIPAL_EXCEEDS_LIMIT");
        if (annualRate == null || annualRate.signum() < 0 || annualRate.compareTo(new BigDecimal("0.12")) > 0)
            throw new ContractViolation("INVALID_ANNUAL_RATE");
        try { annualRate = annualRate.setScale(12, RoundingMode.UNNECESSARY); }
        catch (ArithmeticException ignored) { throw new ContractViolation("RATE_PRECISION_EXCEEDED"); }
        if (paymentDay < 1 || paymentDay > 28) throw new ContractViolation("INVALID_PAYMENT_DAY");
        if (!validTerm(startDate, maturityDate))
            throw new ContractViolation("INVALID_CONTRACT_TERM");
        if (createdAt != null) createdAt = createdAt.truncatedTo(ChronoUnit.MICROS);
        if (updatedAt != null) updatedAt = updatedAt.truncatedTo(ChronoUnit.MICROS);
        if (createdAt == null || updatedAt == null || updatedAt.isBefore(createdAt) || version < 0)
            throw new ContractViolation("INVALID_CONTRACT_REVISION");
        if (status != ContractStatus.ACTIVE && usedPrincipal.signum() != 0)
            throw new ContractViolation("NON_ACTIVE_PRINCIPAL");
    }

    /** Nominal remaining limit, not an authorization to withdraw. No duplicate DB column. */
    public BigDecimal availableLimit() { return agreedLimit.subtract(usedPrincipal); }

    private static boolean validTerm(LocalDate start, LocalDate maturity) {
        try { return start != null && maturity != null && maturity.equals(start.plusYears(1)); }
        catch (DateTimeException ignored) { return false; }
    }

    /** Structural lifecycle validation only. Workflow approval and final debt settlement are separate. */
    public LoanContract transitionTo(ContractStatus target, Instant now) {
        if (!status.canTransitionTo(target)) throw new ContractViolation("INVALID_CONTRACT_TRANSITION");
        return new LoanContract(contractId, memberId, principalLedgerAccountId, agreedLimit, usedPrincipal,
                target, startDate, maturityDate, annualRate, paymentDay, createdAt,
                Objects.requireNonNull(now), Math.incrementExact(version));
    }
}
