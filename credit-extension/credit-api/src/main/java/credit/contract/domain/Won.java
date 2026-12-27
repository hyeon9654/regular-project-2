package credit.contract.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Integer KRW. Never silently round a fractional transaction amount. */
public final class Won {
    private Won() { }

    public static BigDecimal nonNegative(BigDecimal amount) {
        if (amount == null || amount.signum() < 0) throw new ContractViolation("INVALID_WON_AMOUNT");
        try {
            return amount.setScale(0, RoundingMode.UNNECESSARY);
        } catch (ArithmeticException ignored) {
            throw new ContractViolation("FRACTIONAL_WON_AMOUNT");
        }
    }
}
