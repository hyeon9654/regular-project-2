package internal.ledger;

import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class LedgerAccountAuthenticationTest {
    @Test
    void disabledAndMalformedInputsNeverAccessAuthenticationStorage() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        var auth = new LedgerAccountAuthentication(jdbc, redis, false, 5, Duration.ofMinutes(30));
        assertEquals(LedgerErrorCode.ACCOUNT_AUTH_UNAVAILABLE,
                assertThrows(LedgerException.class, () -> auth.verify(7L, 1L, "1234")).getErrorCode());
        for (String value : new String[]{null, "", "123", "12345", "abcd"}) {
            assertEquals(LedgerErrorCode.ACCOUNT_PASSWORD_REQUIRED,
                    assertThrows(LedgerException.class, () -> auth.verify(7L, 1L, value)).getErrorCode());
        }
        verifyNoInteractions(jdbc, redis);
    }

    @Test
    void expiredVerifierOrLostCompletionReplyCannotAuthorizeEvenACorrectPassword() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        String hash = new BCryptPasswordEncoder(4).encode("1234");
        when(jdbc.query(anyString(), org.mockito.ArgumentMatchers.<RowMapper<String>>any(), eq(1L), eq(7L)))
                .thenReturn(List.of(hash));
        var auth = new LedgerAccountAuthentication(jdbc, redis, true, 5, Duration.ofMinutes(30));
        when(redis.execute(org.mockito.ArgumentMatchers.<RedisScript<Long>>any(), anyList(), any(Object[].class)))
                .thenReturn(0L, -1L);
        assertEquals(LedgerErrorCode.ACCOUNT_AUTH_UNAVAILABLE,
                assertThrows(LedgerException.class, () -> auth.verify(7L, 1L, "1234")).getErrorCode());
        reset(redis);
        when(redis.execute(org.mockito.ArgumentMatchers.<RedisScript<Long>>any(), anyList(), any(Object[].class)))
                .thenReturn(0L).thenThrow(new RedisConnectionFailureException("private fixture failure"));
        var error = assertThrows(LedgerException.class, () -> auth.verify(7L, 1L, "1234"));
        assertEquals(LedgerErrorCode.ACCOUNT_AUTH_UNAVAILABLE, error.getErrorCode());
        assertNull(error.getCause());
        assertFalse(error.getMessage().contains("private fixture failure"));
    }

    @Test
    void invalidPoliciesFailClosedAtConstruction() {
        assertThrows(IllegalArgumentException.class, () -> new LedgerAccountAuthentication(
                mock(JdbcTemplate.class), mock(StringRedisTemplate.class), true, 0, Duration.ofMinutes(30)));
        assertThrows(IllegalArgumentException.class, () -> new LedgerAccountAuthentication(
                mock(JdbcTemplate.class), mock(StringRedisTemplate.class), true, 5, Duration.ZERO));
    }
}
