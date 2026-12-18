package external.ai;

import io.lettuce.core.RedisException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/customer/ai")
public class AiHealthController {
    private final AiJobs jobs;

    public AiHealthController(AiJobs jobs) {
        this.jobs = jobs;
    }

    @GetMapping("/health")
    public ResponseEntity<Map<String, String>> health() {
        try {
            if (jobs.workerAvailable()) {
                return ResponseEntity.ok(Map.of("status", "ok"));
            }
        } catch (RedisException e) {
            // 상태 확인에서 Redis 연결이 실패해도 AI를 사용 가능으로 응답하지 않는다.
        }
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of("status", "unavailable"));
    }
}
