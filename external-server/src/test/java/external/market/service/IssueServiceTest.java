package external.market.service;

import external.ai.AiJobs;
import external.market.model.dto.IssueDto;
import external.market.model.dto.IssueRunDto;
import external.market.model.entity.IssueEntity;
import external.market.model.repository.CitationRepository;
import external.market.model.repository.IssueRepository;
import external.market.model.repository.MessageRepository;
import external.market.model.repository.RunRepository;
import io.lettuce.core.RedisException;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class IssueServiceTest {
    private static final LocalDateTime ROUND = LocalDateTime.of(2026, 12, 9, 7, 5);
    private static final IssueService.MarketJob JOB = new IssueService.MarketJob(41, ROUND.toString());

    private final AiJobs jobs = mock(AiJobs.class);
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final RunRepository runs = mock(RunRepository.class);
    private final IssueRepository issues = mock(IssueRepository.class);
    private final CitationRepository citations = mock(CitationRepository.class);
    private final MessageRepository messages = mock(MessageRepository.class);
    private final IssueService service = new IssueService(runs, issues, citations, messages,
            mock(TelegramService.class), jobs, jdbc);

    @Test
    void httpFeedbackRemainsAvailableWithoutAnIssueQueue() {
        ReflectionTestUtils.setField(service, "server3Url", "http://127.0.0.1:8000");
        ReflectionTestUtils.setField(service, "server3Token", "fixture-token");
        assertTrue(service.hasServer3());
        assertFalse(service.hasJobQueue());
        assertFalse(service.start(ROUND));
        verifyNoInteractions(jdbc, runs);
    }

    @Test
    void issueQueueIsIndependentOfTheHttpFeedbackEndpoint() {
        when(jobs.enabled()).thenReturn(true);
        assertTrue(service.hasJobQueue());
        assertFalse(service.hasServer3());
    }

    @Test
    void returnsWhenEnqueuedWithoutWaitingForWorker() {
        when(jobs.enabled()).thenReturn(true);
        when(jdbc.queryForObject(anyString(), eq(Long.class))).thenReturn(41L);
        when(jobs.submit("market", "active", JOB)).thenReturn(1L);

        assertTrue(service.start(ROUND));
        verifyNoInteractions(runs, issues, citations);
    }

    @Test
    void busyQueueDoesNotCreateAnotherRun() {
        when(jobs.enabled()).thenReturn(true);
        when(jdbc.queryForObject(anyString(), eq(Long.class))).thenReturn(41L);
        when(jobs.submit("market", "active", JOB)).thenReturn(-1L);

        assertFalse(service.start(ROUND));
        verifyNoInteractions(runs);
    }

    @Test
    void uncertainRedisSubmissionDoesNotWriteACompetingDatabaseResult() {
        when(jobs.enabled()).thenReturn(true);
        when(jdbc.queryForObject(anyString(), eq(Long.class))).thenReturn(41L);
        when(jobs.submit("market", "active", JOB)).thenThrow(new RedisException("timeout"));

        assertFalse(service.start(ROUND));
        verifyNoInteractions(runs);
    }

    @Test
    void disabledQueueIsNotContacted() {
        assertFalse(service.start(ROUND));
        verify(jobs).enabled();
        verifyNoMoreInteractions(jobs);
        verifyNoInteractions(jdbc, runs);
    }

    @Test
    void replayDoesNotInsertDuplicateIssuesOrCitations() {
        when(jdbc.update(contains("ON CONFLICT (run_id) DO NOTHING"),
                eq(41L), eq(IssueService.JOB), eq(ROUND), eq("성공"))).thenReturn(1, 0);
        when(messages.findAllById(any())).thenReturn(List.of(mock(external.market.model.entity.MessageEntity.class)));
        IssueEntity saved = mock(IssueEntity.class);
        when(saved.getIssueId()).thenReturn(12L);
        when(issues.save(any())).thenReturn(saved);
        IssueDto issue = IssueDto.builder().ranking(1).score(100).title("market").messageIds(List.of(2L)).build();
        IssueRunDto result = IssueRunDto.builder().scheduledFor(ROUND).status("성공").issues(List.of(issue)).build();

        service.applyResult(JOB, result);
        service.applyResult(JOB, result);

        verify(issues).save(any());
        verify(citations).save(any());
    }
}
