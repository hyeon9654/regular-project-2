package internal.ledger;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

/** DB2 내부 전용. PIN/개설 Bean과 분리하며 Redis 변경은 금융 트랜잭션 롤백과 무관하다.
 * 기본 비활성화. 5회/30분은 격리 테스트용 임시 정책이며 운영 승인 또는 금융 쓰기 활성화를 뜻하지 않는다.
 */
@Component
public class LedgerAccountAuthentication {
    private static final String BEGIN = """
            if tonumber(redis.call('GET', KEYS[1]) or '0') >= tonumber(ARGV[1]) then return 2 end
            if not redis.call('SET', KEYS[2], ARGV[2], 'NX', 'PX', ARGV[3]) then return 3 end
            return 0
            """;
    private static final String FINISH = """
            if redis.call('GET', KEYS[2]) ~= ARGV[1] then return -1 end
            local result = 0
            if ARGV[2] == 'true' then
                redis.call('DEL', KEYS[1])
            else
                local count = redis.call('INCR', KEYS[1])
                result = 1
                if count >= tonumber(ARGV[3]) then
                    redis.call('PEXPIRE', KEYS[1], ARGV[4])
                    result = 2
                end
            end
            redis.call('DEL', KEYS[2])
            return result
            """;
    private final JdbcTemplate jdbc;
    private final StringRedisTemplate redis;
    private final boolean enabled;
    private final int maxFailures;
    private final long lockMillis;
    // 계좌 개설의 기존 BCryptPasswordEncoder와 같은 알고리즘·matches 계약. 공통 설정은 변경하지 않는다.
    private final PasswordEncoder passwords = new BCryptPasswordEncoder();

    public LedgerAccountAuthentication(JdbcTemplate jdbc, StringRedisTemplate redis,
            @Value("${fink.ledger.account-auth.enabled:false}") boolean enabled,
            @Value("${fink.ledger.account-auth.max-failures:5}") int maxFailures,
            @Value("${fink.ledger.account-auth.lock-duration:30m}") Duration lockDuration) {
        if (maxFailures < 1 || lockDuration.isNegative() || lockDuration.isZero()
                || lockDuration.toMillis() < 1) throw new IllegalArgumentException("Invalid account authentication policy");
        this.jdbc = jdbc;
        this.redis = redis;
        this.enabled = enabled;
        this.maxFailures = maxFailures;
        this.lockMillis = lockDuration.toMillis();
    }

    public void verify(Long member, Long account, String password) {
        if (password == null || !password.matches("[0-9]{4}")) {
            throw new LedgerException(LedgerErrorCode.ACCOUNT_PASSWORD_REQUIRED);
        }
        if (!enabled) throw new LedgerException(LedgerErrorCode.ACCOUNT_AUTH_UNAVAILABLE);
        // 소유권을 다시 제한한다. 해시가 DB2 밖으로 나가는 DTO는 만들지 않는다.
        List<String> hashes = jdbc.query("SELECT password_hash FROM account WHERE account_id = ? AND member_id = ?",
                (row, index) -> row.getString(1), account, member);
        if (hashes.size() != 1) throw new LedgerException(LedgerErrorCode.NOT_FOUND);
        String hash = hashes.get(0);
        if (hash == null || !hash.matches("\\$2[aby]\\$[0-9]{2}\\$[./A-Za-z0-9]{53}")) {
            throw new LedgerException(LedgerErrorCode.ACCOUNT_AUTH_UNAVAILABLE);
        }
        String prefix = "fink:ledger:account-auth:{" + member + ":" + account + "}:";
        List<String> keys = List.of(prefix + "failures", prefix + "verifying");
        String token = UUID.randomUUID().toString();
        try {
            Long begin = redis.execute(new DefaultRedisScript<>(BEGIN, Long.class), keys,
                    Integer.toString(maxFailures), token, "30000");
            for (int waiting = 0; Long.valueOf(3).equals(begin) && waiting < 100; waiting++) {
                try { Thread.sleep(20); }
                catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new LedgerException(LedgerErrorCode.ACCOUNT_AUTH_UNAVAILABLE);
                }
                begin = redis.execute(new DefaultRedisScript<>(BEGIN, Long.class), keys,
                        Integer.toString(maxFailures), token, "30000");
            }
            if (Long.valueOf(2).equals(begin)) throw new LedgerException(LedgerErrorCode.ACCOUNT_PASSWORD_LOCKED);
            if (Long.valueOf(3).equals(begin)) throw new LedgerException(LedgerErrorCode.ACCOUNT_AUTH_BUSY);
            if (!Long.valueOf(0).equals(begin)) throw new LedgerException(LedgerErrorCode.ACCOUNT_AUTH_UNAVAILABLE);
            boolean matches = passwords.matches(password, hash);
            // 검증 중 JVM이 멈추거나 임대가 만료되면 성공도 허용하지 않는다. 오래된 검증은 카운터를 바꾸지 못한다.
            Long finish = redis.execute(new DefaultRedisScript<>(FINISH, Long.class), keys,
                    token, Boolean.toString(matches), Integer.toString(maxFailures), Long.toString(lockMillis));
            if (Long.valueOf(0).equals(finish)) return;
            if (Long.valueOf(1).equals(finish)) throw new LedgerException(LedgerErrorCode.ACCOUNT_PASSWORD_MISMATCH);
            if (Long.valueOf(2).equals(finish)) throw new LedgerException(LedgerErrorCode.ACCOUNT_PASSWORD_LOCKED);
            throw new LedgerException(LedgerErrorCode.ACCOUNT_AUTH_UNAVAILABLE);
        } catch (LedgerException error) {
            throw error;
        } catch (RuntimeException error) {
            // Redis 원문, 비밀번호, 해시를 예외 원인/로그에 넣지 않는다. 임대는 최대 30초 후 해제된다.
            throw new LedgerException(LedgerErrorCode.ACCOUNT_AUTH_UNAVAILABLE);
        }
    }
}
