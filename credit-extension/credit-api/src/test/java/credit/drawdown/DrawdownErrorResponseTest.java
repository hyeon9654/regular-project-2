package credit.drawdown;

import credit.common.exception.GlobalExceptionHandler;
import credit.drawdown.domain.*;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class DrawdownErrorResponseTest {
    @RestController static class TestOnlyController {
        @GetMapping("/test-error/{code}") void error(@PathVariable("code") String code) {
            throw new DrawdownViolation(DrawdownError.valueOf(code));
        }
    }
    @Test void businessAndUncertainOutcomesHaveSafeTwoFieldEnvelopes() throws Exception {
        var mvc=MockMvcBuilders.standaloneSetup(new TestOnlyController()).setControllerAdvice(new GlobalExceptionHandler()).build();
        for(var c:new Object[][]{{"IDEMPOTENCY_CONFLICT",409},{"INVALID_DRAWDOWN_AMOUNT",400},{"TRANSACTION_OUTCOME_UNKNOWN",503}})
            mvc.perform(get("/test-error/"+c[0])).andExpect(status().is((int)c[1]))
                    .andExpect(jsonPath("$.code").value(c[0])).andExpect(jsonPath("$.message").isString())
                    .andExpect(jsonPath("$.requestId").doesNotExist()).andExpect(jsonPath("$.*").isArray())
                    .andExpect(jsonPath("$.*",org.hamcrest.Matchers.hasSize(2)));
    }
}
