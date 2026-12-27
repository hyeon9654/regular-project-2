package credit.web;

import java.time.Clock;
import java.time.LocalDate;
import java.util.Map;
import javax.sql.DataSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class HealthController {
    private final Clock clock;
    private final ObjectProvider<DataSource> database;
    private final ObjectProvider<RedisConnectionFactory> redis;
    public HealthController(Clock clock, ObjectProvider<DataSource> database,
                            ObjectProvider<RedisConnectionFactory> redis) {
        this.clock = clock; this.database = database; this.redis = redis;
    }

    @GetMapping("/health")
    public Map<String, String> health() {
        return Map.of("status", "UP", "service", "credit-api", "businessZone", clock.getZone().getId(),
                "businessDate", LocalDate.now(clock).toString());
    }

    @GetMapping("/health/ready")
    public ResponseEntity<Map<String, String>> ready() {
        String dbState = database.getIfAvailable() == null ? "NOT_CONFIGURED" : "DOWN";
        String redisState = redis.getIfAvailable() == null ? "NOT_CONFIGURED" : "DOWN";
        if (database.getIfAvailable() != null) {
            try {
                new JdbcTemplate(database.getObject()).queryForObject("SELECT 1", Integer.class);
                dbState = "UP";
            } catch (RuntimeException ignored) { /* Safe aggregate state only. */ }
        }
        if (redis.getIfAvailable() != null) {
            try (var connection = redis.getObject().getConnection()) {
                if ("PONG".equals(connection.ping())) redisState = "UP";
            } catch (RuntimeException ignored) { /* Never connect to a fallback Redis. */ }
        }
        String status = "UP".equals(dbState) && "UP".equals(redisState) ? "UP"
                : "NOT_CONFIGURED".equals(dbState) || "NOT_CONFIGURED".equals(redisState) ? "NOT_CONFIGURED" : "DOWN";
        return ResponseEntity.status("UP".equals(status) ? 200 : 503)
                .body(Map.of("status", status, "database", dbState, "redis", redisState));
    }
}
