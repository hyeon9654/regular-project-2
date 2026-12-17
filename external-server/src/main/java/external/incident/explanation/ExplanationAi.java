package external.incident.explanation;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;

import java.time.Duration;
import java.time.LocalDateTime;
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
    record Trade(String requestType, String amount, String requestedAt, String recipientAccount) {}
    record Input(String narrative, Trade trade, File file) {}

    JsonNode analyze(long id) {
        if (token.isBlank()) throw new IllegalStateException("Explanation AI token is missing");
        var rows = db.query("""
                SELECT x.narrative, t.request_type, t.amount, t.created_at, t.to_account_no,
                       e.file_id, e.storage_key
                FROM public.explanation x JOIN public.incident i USING (case_id)
                JOIN public.transfer t USING (request_id) JOIN public.evidence e USING (explanation_id)
                WHERE x.explanation_id=? ORDER BY e.file_id
                """, (r,n) -> new Input(r.getString("narrative"),
                new Trade(r.getString("request_type"), r.getBigDecimal("amount").toPlainString(),
                        r.getObject("created_at", LocalDateTime.class).toString(), r.getString("to_account_no")),
                new File(r.getLong("file_id"), r.getString("storage_key"))), id);
        if (rows.isEmpty()) throw new IllegalStateException("No evidence for analysis");

        Input input = rows.get(0);
        JsonNode result = client.post().uri("/internal/explanations/analyze")
                .header("X-Explanation-Token", token)
                .body(Map.of("explanationId", id, "files", rows.stream().map(Input::file).toList(),
                        "narrative", input.narrative, "trade", input.trade))
                .retrieve().body(JsonNode.class);
        if (result == null || !result.path("explanationId").isIntegralNumber()
                || result.path("explanationId").asLong() != id
                || !result.path("findings").isArray() || result.path("findings").isEmpty()
                || !nonBlank(result.path("documentSummary")) || !nonBlank(result.path("modelVersion"))
                || !nonBlank(result.path("promptVersion"))) {
            throw new IllegalStateException("Invalid explanation analysis response");
        }
        return result;
    }

    private static boolean nonBlank(JsonNode value) {
        return value.isString() && !value.asString().isBlank();
    }
}
