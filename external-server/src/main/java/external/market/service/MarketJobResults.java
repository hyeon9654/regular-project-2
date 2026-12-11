package external.market.service;

import external.ai.AiJobs;
import external.market.model.dto.IssueRunDto;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.util.Map;

@Component
@RequiredArgsConstructor
@Slf4j
class MarketJobResults {
    private final AiJobs jobs;
    private final IssueService issues;
    private final JsonMapper json;

    @Scheduled(fixedDelayString = "${ai.jobs.result-poll-ms:1000}", scheduler = "aiJobResultScheduler")
    void consume() {
        if (!jobs.enabled()) {
            return;
        }
        try {
            Map<String, String> record = jobs.read("market", "active");
            String status = record.get("status");
            if (!"SUCCEEDED".equals(status) && !"FAILED".equals(status)) {
                return;
            }
            String payload = record.get("payload");
            IssueService.MarketJob job = json.readValue(payload, IssueService.MarketJob.class);
            issues.applyResult(job, readResult(record.get("result")));
            jobs.acknowledgeMarket(payload);
        } catch (RuntimeException error) {
            log.warn("시황 큐 결과 반영 실패, 다음 조회에서 재시도 ({})", error.getClass().getSimpleName());
        }
    }

    private IssueRunDto readResult(String result) {
        if (result == null) {
            return null;
        }
        try {
            return json.readValue(result, IssueRunDto.class);
        } catch (JacksonException error) {
            return null;
        }
    }
}
