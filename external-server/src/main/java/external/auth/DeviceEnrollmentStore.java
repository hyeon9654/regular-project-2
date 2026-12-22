package external.auth;

import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;

@Component
@RequiredArgsConstructor
class DeviceEnrollmentStore {
    static final int OTP_SECONDS = 180;
    private static final String PREFIX = "auth:device-enrollment:";
    private final StringRedisTemplate redis;

    // 전화번호당 발송 간격과 누적 한도, 최신 요청 교체를 한 번에 처리한다.
    private static final DefaultRedisScript<Long> OPEN = new DefaultRedisScript<>("""
            if redis.call('EXISTS', KEYS[2]) == 1 then return 0 end
            if tonumber(redis.call('GET', KEYS[3]) or '0') >= 5 then return 0 end
            if redis.call('INCR', KEYS[3]) == 1 then redis.call('EXPIRE', KEYS[3], 3600) end
            redis.call('SET', KEYS[2], '1', 'EX', 30)
            redis.call('DEL', KEYS[1])
            redis.call('HSET', KEYS[1], 'id', ARGV[1], 'device', ARGV[2], 'state', 'pending', 'attempts', 0)
            redis.call('EXPIRE', KEYS[1], ARGV[3])
            return 1
            """, Long.class);

    private static final DefaultRedisScript<Long> LIMIT = new DefaultRedisScript<>("""
            if tonumber(redis.call('GET', KEYS[1]) or '0') >= tonumber(ARGV[1]) then return 0 end
            if redis.call('INCR', KEYS[1]) == 1 then redis.call('EXPIRE', KEYS[1], ARGV[2]) end
            return 1
            """, Long.class);

    private static final DefaultRedisScript<Long> READY = new DefaultRedisScript<>("""
            if redis.call('HGET', KEYS[1], 'id') ~= ARGV[1]
                or redis.call('HGET', KEYS[1], 'state') ~= 'pending' then return 0 end
            redis.call('HSET', KEYS[1], 'member', ARGV[2], 'oldDevice', ARGV[3], 'otpHash', ARGV[4], 'state', 'ready')
            return 1
            """, Long.class);

    // 확인 시도를 먼저 차감하고, 이 요청에서 OTP를 확인할 호출을 하나로 제한한다.
    private static final DefaultRedisScript<List> CLAIM = new DefaultRedisScript<>("""
            if redis.call('HGET', KEYS[1], 'id') ~= ARGV[1]
                or redis.call('HGET', KEYS[1], 'device') ~= ARGV[2]
                or redis.call('HGET', KEYS[1], 'state') ~= 'ready'
                or tonumber(redis.call('HGET', KEYS[1], 'attempts') or '5') >= 5 then return {} end
            redis.call('HINCRBY', KEYS[1], 'attempts', 1)
            redis.call('HSET', KEYS[1], 'state', 'checking')
            return redis.call('HMGET', KEYS[1], 'member', 'oldDevice', 'otpHash')
            """, List.class);

    private static final DefaultRedisScript<Long> FINISH = new DefaultRedisScript<>("""
            if redis.call('HGET', KEYS[1], 'id') ~= ARGV[1]
                or redis.call('HGET', KEYS[1], 'state') ~= ARGV[2] then return 0 end
            if ARGV[3] == 'delete' then return redis.call('DEL', KEYS[1]) end
            redis.call('HSET', KEYS[1], 'state', 'ready')
            return 1
            """, Long.class);

    boolean open(String phone, String id, String deviceUuid) {
        String base = phoneKey(phone);
        return accepted(redis.execute(OPEN, List.of(base + "request", base + "wait", base + "hour"),
                id, deviceUuid, Integer.toString(OTP_SECONDS)));
    }

    boolean allow(String scope, String value, int limit, int seconds) {
        return accepted(redis.execute(LIMIT, List.of(PREFIX + scope + ":" + digest(value)),
                Integer.toString(limit), Integer.toString(seconds)));
    }

    boolean ready(String phone, String id, Long memberId, String oldUuid, String otpHash) {
        return accepted(redis.execute(READY, requestKey(phone), id, memberId.toString(), oldUuid, otpHash));
    }

    Challenge claim(String phone, String id, String deviceUuid) {
        List<?> fields = redis.execute(CLAIM, requestKey(phone), id, deviceUuid);
        if (fields == null || fields.size() != 3) return null;
        return new Challenge(Long.valueOf((String) fields.get(0)), (String) fields.get(1),
                (String) fields.get(2));
    }

    void release(String phone, String id) {
        redis.execute(FINISH, requestKey(phone), id, "checking", "release");
    }

    boolean consume(String phone, String id) {
        return accepted(redis.execute(FINISH, requestKey(phone), id, "checking", "delete"));
    }

    void discardUnsent(String phone, String id) {
        redis.execute(FINISH, requestKey(phone), id, "ready", "delete");
    }

    private List<String> requestKey(String phone) {
        return List.of(phoneKey(phone) + "request");
    }

    private String phoneKey(String phone) {
        return PREFIX + "phone:{" + digest(phone) + "}:";
    }

    private String digest(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 unavailable", error);
        }
    }

    private boolean accepted(Long result) {
        return Long.valueOf(1).equals(result);
    }

    record Challenge(Long memberId, String oldUuid, String otpHash) {}
}
