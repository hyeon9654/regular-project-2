package external.rule;

import external.ai.AiJobs;
import external.common.exception.BusinessException;
import external.market.MarketRedis;
import external.rule.dto.RuleAskRequest;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class RuleAskServiceTest {
    private final AiJobs jobs = mock(AiJobs.class);
    private final MarketRedis cleanup = mock(MarketRedis.class);
    private final RuleAskService service = new RuleAskService(jobs, cleanup, JsonMapper.builder().build());

    @Test void disabledQueueNeverSubmits() {
        assertThrows(BusinessException.class, () -> service.ask(new RuleAskRequest("fixture")));
        verify(jobs, never()).submit(anyString(), anyString(), any());
        verifyNoInteractions(cleanup);
    }

    @Test void readsAnswerAndCleansOnlyRuleJob() {
        when(jobs.enabled()).thenReturn(true);
        when(jobs.submit(eq("rule"), anyString(), any())).thenReturn(1L);
        when(jobs.read(eq("rule"), anyString())).thenReturn(Map.of("status", "SUCCEEDED", "result", "{\"answer\":\"fixture\",\"laws\":[]}"));
        assertEquals("fixture", service.ask(new RuleAskRequest("question")).answer());
        verify(cleanup).finish(eq("rule"), anyString(), eq("{\"question\":\"question\"}"));
    }

    @Test void redisFailureStaysErrorAndCleanupIsAttempted() {
        when(jobs.enabled()).thenReturn(true);
        when(jobs.submit(eq("rule"), anyString(), any())).thenThrow(new IllegalStateException("fixture"));
        assertThrows(BusinessException.class, () -> service.ask(new RuleAskRequest("question")));
        verify(cleanup).finish(eq("rule"), anyString(), anyString());
    }
}
