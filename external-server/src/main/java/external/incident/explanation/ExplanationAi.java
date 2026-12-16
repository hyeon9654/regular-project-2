package external.incident.explanation;

import external.common.exception.BusinessException;
import external.common.exception.CommonErrorCode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.time.Duration;
import java.util.List;
import java.util.Map;

@Service
class ExplanationAi {
    private final RestClient client;
    private final JdbcTemplate db;
    private final String token;

    ExplanationAi(JdbcTemplate db, @Value("${explanation.ai-url:http://127.0.0.1:8000}") String url,
                  @Value("${explanation.ai-token:${EXPLANATION_INBOUND_TOKEN:}}") String token) {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(5));
        factory.setReadTimeout(Duration.ofSeconds(180));
        this.db = db;
        this.token = token;
        client = RestClient.builder().baseUrl(url).requestFactory(factory).build();
    }

    record File(long fileId, String storageKey) {}
    record Input(long id, String narrative, File file) {}
    record Ocr(long explanationId, List<Object> documents) {}
    record Result(long explanationId, List<Object> findings) {}

    Result compare(String no, long actor, long event) {
        var rows = db.query("""
                SELECT x.explanation_id,x.narrative,e.file_id,e.storage_key FROM public.incident i
                JOIN LATERAL (SELECT * FROM public.explanation WHERE case_id=i.case_id
                    ORDER BY created_at DESC,explanation_id DESC LIMIT 1) x ON true
                JOIN public.evidence e USING(explanation_id)
                WHERE i.case_no=? AND i.assignee_id=? AND ?=(SELECT event_id FROM public.progress
                    WHERE case_id=i.case_id ORDER BY created_at DESC,event_id DESC LIMIT 1)
                ORDER BY e.file_id
                """, (r,n) -> new Input(r.getLong(1),r.getString(2),new File(r.getLong(3),r.getString(4))),
                no,actor,event);
        if (rows.isEmpty()) throw new BusinessException(CommonErrorCode.NOT_FOUND);
        if (token.isBlank()) throw unavailable();
        var x = rows.get(0);
        try {
            Ocr ocr = client.post().uri("/internal/explanations/ocr").header("X-Explanation-Token",token)
                    .body(Map.of("explanationId",x.id,"files",rows.stream().map(Input::file).toList()))
                    .retrieve().body(Ocr.class);
            if (ocr==null || ocr.explanationId!=x.id || ocr.documents==null) throw unavailable();
            Result result = client.post().uri("/internal/explanations/review").header("X-Explanation-Token",token)
                    .body(Map.of("explanationId",x.id,"documents",ocr.documents,"narrative",x.narrative))
                    .retrieve().body(Result.class);
            if (result==null || result.explanationId!=x.id || result.findings==null) throw unavailable();
            return result;
        } catch (RestClientException e) {
            throw unavailable();
        }
    }

    private BusinessException unavailable() {
        return new BusinessException(ReviewWorkflow.WorkflowError.AI_UNAVAILABLE);
    }
}
