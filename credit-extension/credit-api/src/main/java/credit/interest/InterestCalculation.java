package credit.interest;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;

/** Daily-close educational policy. Retain 12 decimals; do not truncate to won here. */
public final class InterestCalculation {
    private InterestCalculation() {}
    public static BigDecimal daily(BigDecimal principal,BigDecimal annualRate,LocalDate day) {
        if(principal==null || annualRate==null || day==null || principal.signum()<0
            || principal.stripTrailingZeros().scale()>0 || annualRate.signum()<0
            || annualRate.compareTo(new BigDecimal("0.15"))>0) throw new IllegalArgumentException("Invalid interest inputs");
        return principal.multiply(annualRate).divide(BigDecimal.valueOf(day.lengthOfYear()),12,RoundingMode.HALF_EVEN);
    }
}
