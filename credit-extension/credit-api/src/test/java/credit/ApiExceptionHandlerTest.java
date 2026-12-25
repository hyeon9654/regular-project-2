package credit;

import credit.common.exception.GlobalExceptionHandler;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ApiExceptionHandlerTest {
    @RestController static class FaultController {
        @GetMapping("/test-fault") String fault() { throw new IllegalStateException("private-connection-details"); }
    }
    @Test void unexpectedErrorsUseASafeEnvelope() throws Exception {
        var mvc = MockMvcBuilders.standaloneSetup(new FaultController())
                .setControllerAdvice(new GlobalExceptionHandler()).build();
        mvc.perform(get("/test-fault")).andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(jsonPath("$.requestId").doesNotExist())
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("private-connection-details"))));
    }
}
