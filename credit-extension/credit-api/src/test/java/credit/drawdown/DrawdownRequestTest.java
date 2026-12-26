package credit.drawdown;

import credit.drawdown.domain.*;
import credit.drawdown.repository.DrawdownRepository;
import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class DrawdownRequestTest {
    @Test void acceptsOneWonAndNormalizesWithoutApplyingContractLimitStep() {
        var a=new DrawdownRequest(UUID.randomUUID(),new BigDecimal("1.000"),"request:one");
        assertThat(a.amount()).isEqualTo(new BigDecimal("1"));
        assertThat(new DrawdownRequest(a.contractId(),new BigDecimal("123456"),"other").amount())
                .isEqualByComparingTo("123456");
    }
    @Test void rejectsZeroNegativeFractionalOrMissingAmount() {
        for (BigDecimal amount : new BigDecimal[]{BigDecimal.ZERO,new BigDecimal("-1"),new BigDecimal("0.1"),null})
            assertThatThrownBy(()->new DrawdownRequest(UUID.randomUUID(),amount,"key"))
                    .isInstanceOfSatisfying(DrawdownViolation.class,e->assertThat(e.code()).isEqualTo("INVALID_DRAWDOWN_AMOUNT"));
    }
    @Test void keysAreExplicitCaseSensitiveBoundedAndNotTrimmed() {
        for (String key : new String[]{null,""," ","trailing ","a/b","x".repeat(129)})
            assertThatThrownBy(()->new DrawdownRequest(UUID.randomUUID(),BigDecimal.ONE,key))
                    .isInstanceOfSatisfying(DrawdownViolation.class,e->assertThat(e.code()).isEqualTo("INVALID_IDEMPOTENCY_KEY"));
        assertThat(new DrawdownRequest(UUID.randomUUID(),BigDecimal.ONE,"Key").idempotencyKey()).isEqualTo("Key");
    }
    @Test void repositoryRejectsUseWithoutTransactionBeforeTouchingJdbc() {
        var jdbc=mock(JdbcTemplate.class);var repository=new DrawdownRepository(jdbc);
        assertThatThrownBy(()->repository.reserve(UUID.randomUUID(),new DrawdownRequest(UUID.randomUUID(),BigDecimal.ONE,"key")))
                .isInstanceOf(DrawdownViolation.class);
        assertThatThrownBy(()->repository.execute(UUID.randomUUID())).isInstanceOf(DrawdownViolation.class);
        assertThatThrownBy(()->repository.principalBalance(UUID.randomUUID())).isInstanceOf(DrawdownViolation.class);
        verifyNoInteractions(jdbc);
    }
}
