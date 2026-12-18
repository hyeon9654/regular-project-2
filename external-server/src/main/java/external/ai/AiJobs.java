package external.ai;

import io.lettuce.core.RedisClient;
import io.lettuce.core.RedisURI;
import io.lettuce.core.ScriptOutputType;
import io.lettuce.core.api.StatefulRedisConnection;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.time.Duration;
import java.util.Map;
import java.util.Set;

@Component
public class AiJobs implements DisposableBean {
    private static final String PREFIX = "ai:jobs:";
    private static final String SUBMIT = """
            local existing = redis.call('HGET', KEYS[1], 'payload')
            if existing then
                if existing == ARGV[2] then return 0 end
                return -1
            end
            local fingerprint = redis.call('HGET', KEYS[1], 'payload_fingerprint')
            if fingerprint then
                if fingerprint == redis.sha1hex(ARGV[2]) then return 0 end
                return -1
            end
            redis.call('HSET', KEYS[1], 'status', 'QUEUED', 'payload', ARGV[2])
            redis.call('LPUSH', KEYS[2], ARGV[1])
            return 1
            """;
    private static final String ACK_MARKET = """
            if redis.call('HGET', KEYS[1], 'payload') == ARGV[1] then
                return redis.call('DEL', KEYS[1])
            end
            return 0
            """;

    private final JsonMapper json;
    private final RedisClient client;
    private StatefulRedisConnection<String, String> connection;

    public AiJobs(@Value("${ai.jobs.redis.url:}") String url, JsonMapper json) {
        this.json = json;
        if (url.isBlank()) {
            this.client = null;
            return;
        }
        URI endpoint = URI.create(url);
        if (endpoint.getHost() == null || endpoint.getRawQuery() != null || endpoint.getRawFragment() != null
                || (!"rediss".equals(endpoint.getScheme()) && !("redis".equals(endpoint.getScheme())
                && Set.of("localhost", "127.0.0.1", "[::1]").contains(endpoint.getHost())))) {
            throw new IllegalArgumentException("AI job Redis requires TLS or a loopback connection");
        }
        RedisURI redisUri = RedisURI.create(url);
        redisUri.setTimeout(Duration.ofSeconds(3));
        this.client = RedisClient.create(redisUri);
    }

    public boolean enabled() {
        return client != null;
    }

    public boolean workerAvailable() {
        return enabled() && "ok".equals(connection().sync().get("ai:worker:heartbeat"));
    }

    public long submit(String type, String id, Object payload) {
        return connection().sync().eval(SUBMIT, ScriptOutputType.INTEGER,
                new String[]{jobKey(type, id), PREFIX + type + ":ready"}, id, json.writeValueAsString(payload));
    }

    public Map<String, String> read(String type, String id) {
        return connection().sync().hgetall(jobKey(type, id));
    }

    public <T> T evaluate(String script, ScriptOutputType output, String[] keys, String... args) {
        return connection().sync().eval(script, output, keys, args);
    }

    public void acknowledgeMarket(String payload) {
        connection().sync().eval(ACK_MARKET, ScriptOutputType.INTEGER,
                new String[]{jobKey("market", "active")}, payload);
    }

    private static String jobKey(String type, String id) {
        return PREFIX + type + ":job:" + id;
    }

    private synchronized StatefulRedisConnection<String, String> connection() {
        if (client == null) {
            throw new IllegalStateException("AI job Redis is disabled");
        }
        if (connection == null || !connection.isOpen()) {
            connection = client.connect();
        }
        return connection;
    }

    @Override
    public synchronized void destroy() {
        if (client != null) {
            client.shutdown();
        }
    }
}
