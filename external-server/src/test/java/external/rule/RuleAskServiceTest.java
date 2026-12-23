package external.rule;

import external.ai.AiJobs;
import external.common.exception.BusinessException;
import external.common.exception.CommonErrorCode;
import external.market.MarketRedis;
import external.rule.dto.CaseReason;
import external.rule.dto.RuleAskRequest;
import external.rule.dto.RuleKind;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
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
    private final CaseReasonService caseReasonService = mock(CaseReasonService.class);   // 가짜 소명 서비스
    private final RuleAskService service = new RuleAskService(jobs, cleanup, mapper, caseCheckService, caseReasonService);   // 값 5개로 만들기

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

    // 내 사건이면 소명이 일감에 실리는지
    @Test void myCaseSendsReason() {
        when(jobs.enabled()).thenReturn(true);                              // 큐가 켜져 있음
        when(jobs.submit(eq("rule"), anyString(), any())).thenReturn(1L);   // 일감 넣기 성공
        when(jobs.read(eq("rule"), anyString())).thenReturn(Map.of("status", "SUCCEEDED", "result", "{\"answer\":\"fixture\",\"laws\":[]}"));   // 서버3이 답함
        when(caseReasonService.findReason("CASE-1")).thenReturn(new CaseReason("친구", "빌린 돈"));   // 소명이 있는 사건
        service.ask(new RuleAskRequest("question", RuleKind.AUTO, "CASE-1"), 1L);   // 사건 화면에서 질문
        ArgumentCaptor<Object> job = ArgumentCaptor.forClass(Object.class); // 📦 Mockito 제공: 넘긴 값을 붙잡아 둠
        verify(jobs).submit(eq("rule"), anyString(), job.capture());        // 넣은 일감 붙잡기
        assertTrue(mapper.writeValueAsString(job.getValue()).contains("빌린 돈"));   // 일감에 소명이 들었는지 보기
    }

    // 남의 사건이면 소명을 꺼내지도 보내지도 않는지
    @Test void otherCaseNeverReadsReason() {
        when(jobs.enabled()).thenReturn(true);                              // 큐가 켜져 있음
        when(caseCheckService.findFacts("CASE-2", 1L)).thenThrow(new BusinessException(CommonErrorCode.NOT_FOUND));   // 내 사건이 아님
        assertThrows(BusinessException.class, () -> service.ask(new RuleAskRequest("question", RuleKind.AUTO, "CASE-2"), 1L));   // 404로 멈춤
        verifyNoInteractions(caseReasonService);                            // 소명을 한 번도 안 꺼냄
        verify(jobs, never()).submit(anyString(), anyString(), any());      // 일감도 안 보냄
    }

    // 답을 기다리기 전에 10분 만료를 거는지
    @Test void timeOverIsSetBeforeWaiting() {
        when(jobs.enabled()).thenReturn(true);                              // 큐가 켜져 있음
        when(jobs.submit(eq("rule"), anyString(), any())).thenReturn(1L);   // 일감 넣기 성공
        when(jobs.read(eq("rule"), anyString())).thenReturn(Map.of("status", "SUCCEEDED", "result", "{\"answer\":\"fixture\",\"laws\":[]}"));   // 서버3이 답함
        service.ask(new RuleAskRequest("question", RuleKind.LAW, null), 1L);
        InOrder order = inOrder(jobs);                                      // 📦 Mockito 제공: 부른 순서 보기
        order.verify(jobs).submit(eq("rule"), anyString(), any());          // 1. 일감 넣기
        order.verify(jobs).evaluate(contains("EXPIRE"), any(), any(String[].class), eq("600"));   // 2. 600초 만료 걸기
        order.verify(jobs).read(eq("rule"), anyString());                   // 3. 답 기다리기
    }
}
