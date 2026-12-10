package external.ai;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.Map;

@RestController
@RequestMapping("/api/customer/ai")
public class AiHealthController {
    private final RestClient aiClient;

    public AiHealthController(RestClient.Builder builder,
                              @Value("${ai.base-url:http://127.0.0.1:8000}") String baseUrl) {
        this.aiClient = builder.clone().baseUrl(baseUrl).build();
    }

    @GetMapping("/health")
    public ResponseEntity<Map<String, String>> health() {
        try {
            var response = aiClient.get().uri("/health").retrieve().toEntity(AiHealth.class);
            AiHealth body = response.getBody();
            if (response.getStatusCode().value() == 200 && body != null && "ok".equals(body.status())) {
                return ResponseEntity.ok(Map.of("status", "ok"));
            }
        } catch (ResourceAccessException e) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Map.of("status", "unavailable"));
        } catch (RestClientException e) {
            return badResponse();
        }
        return badResponse();
    }

    private ResponseEntity<Map<String, String>> badResponse() {
        return ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                .body(Map.of("status", "invalid_response"));
    }

    public record AiHealth(String status) {
    }
}
