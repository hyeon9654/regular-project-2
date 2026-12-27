package credit.drawdown;
import credit.repayment.domain.RepaymentRequest;
import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;
class RepaymentRequestTest {
 @Test void positiveIntegerWonOnly(){for(String value:new String[]{"0","-1","0.1"})assertThatThrownBy(()->new RepaymentRequest(UUID.randomUUID(),new BigDecimal(value),"key")).isInstanceOf(credit.drawdown.domain.DrawdownViolation.class);assertThat(new RepaymentRequest(UUID.randomUUID(),new BigDecimal("1.000"),"key").amount()).isEqualTo(BigDecimal.ONE);}
}
