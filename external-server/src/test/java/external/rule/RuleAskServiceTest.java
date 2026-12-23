package external.rule;

import external.ai.AiJobs;
import external.common.exception.BusinessException;
import external.market.MarketRedis;
import external.rule.dto.RuleAskRequest;
import external.rule.dto.RuleKind;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.json.JsonMapper;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class RuleAskServiceTest {
    private final AiJobs jobs = mock(AiJobs.class);
    private final MarketRedis cleanup = mock(MarketRedis.class);
    private final CaseCheckService caseCheckService = mock(CaseCheckService.class);   // 가짜 사건 조사 서비스
    private final JsonMapper mapper = JsonMapper.builder().build();   // 📦 Jackson 제공: 객체를 JSON 글자로 바꿈
    private final RuleAskService service = new RuleAskService(jobs, cleanup, mapper, caseCheckService);   // 값 4개로 만들기

    @Test void disabledQueueNeverSubmits() {
        assertThrows(BusinessException.class, () -> service.ask(new RuleAskRequest("fixture", RuleKind.LAW, null), 1L));
        verify(jobs, never()).submit(anyString(), anyString(), any());
        verifyNoInteractions(cleanup);
    }

    @Test void readsAnswerAndCleansOnlyRuleJob() {
        when(jobs.enabled()).thenReturn(true);
        when(jobs.submit(eq("rule"), anyString(), any())).thenReturn(1L);
        when(jobs.read(eq("rule"), anyString())).thenReturn(Map.of("status", "SUCCEEDED", "result", "{\"answer\":\"fixture\",\"laws\":[]}"));
        assertEquals("fixture", service.ask(new RuleAskRequest("question", RuleKind.LAW, null), 1L).answer());
        ArgumentCaptor<Object> job = ArgumentCaptor.forClass(Object.class);   // 📦 Mockito 제공: 넘긴 값을 붙잡아 둠
        verify(jobs).submit(eq("rule"), anyString(), job.capture());          // 큐에 넣은 일감 붙잡기
        verify(cleanup).finish(eq("rule"), anyString(), eq(mapper.writeValueAsString(job.getValue())));   // 넣은 일감과 지운 일감이 같은지 보기
    }

    @Test void redisFailureStaysErrorAndCleanupIsAttempted() {
        when(jobs.enabled()).thenReturn(true);
        when(jobs.submit(eq("rule"), anyString(), any())).thenThrow(new IllegalStateException("fixture"));
        assertThrows(BusinessException.class, () -> service.ask(new RuleAskRequest("question", RuleKind.LAW, null), 1L));
        verify(cleanup).finish(eq("rule"), anyString(), anyString());
    }
}
