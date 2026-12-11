package external.market.service;

import external.ai.AiJobs;
import external.market.model.dto.IssueRunDto;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import tools.jackson.databind.json.JsonMapper;

import java.util.Map;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class MarketJobResultsTest {
    @Test
    void keepsResultUntilDatabaseWriteSucceeds() {
        AiJobs jobs = mock(AiJobs.class);
        IssueService issues = mock(IssueService.class);
        JsonMapper json = JsonMapper.builder().findAndAddModules().build();
        MarketJobResults consumer = new MarketJobResults(jobs, issues, json);
        IssueService.MarketJob job = new IssueService.MarketJob(41, "2026-12-09T07:05:00");
        String payload = json.writeValueAsString(job);
        when(jobs.enabled()).thenReturn(true);
        when(jobs.read("market", "active")).thenReturn(Map.of(
                "status", "SUCCEEDED", "payload", payload,
                "result", "{\"scheduledFor\":\"2026-12-09T07:05:00\",\"status\":\"자료 없음\",\"issues\":[]}"));
        doThrow(new DataAccessResourceFailureException("synthetic failure")).doNothing()
                .when(issues).applyResult(eq(job), any(IssueRunDto.class));

        consumer.consume();
        verify(jobs, never()).acknowledgeMarket(anyString());

        consumer.consume();
        var order = inOrder(issues, jobs);
        order.verify(issues, times(2)).applyResult(eq(job),
                argThat(result -> "자료 없음".equals(result.getStatus())));
        order.verify(jobs).acknowledgeMarket(payload);
    }
}
