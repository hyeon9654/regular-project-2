package credit.interest;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;
class InterestCalculationTest {
 @Test void leap_year_and_zero_principal() {
  assertThat(InterestCalculation.daily(new BigDecimal("1000000"),new BigDecimal(".05"),LocalDate.of(2024,2,29))).isEqualByComparingTo("136.612021857923");
  assertThat(InterestCalculation.daily(BigDecimal.ZERO,new BigDecimal(".12"),LocalDate.of(2025,1,1))).isEqualByComparingTo("0");
 }
 @Test void precision_and_half_even_ties_are_preserved_until_billing() {
  assertThat(InterestCalculation.daily(BigDecimal.ONE,new BigDecimal("0.0000000001825"),LocalDate.of(2025,1,1))).isEqualByComparingTo("0");
  assertThat(InterestCalculation.daily(BigDecimal.ONE,new BigDecimal("0.0000000005475"),LocalDate.of(2025,1,1))).isEqualByComparingTo("0.000000000002");
 }
}
