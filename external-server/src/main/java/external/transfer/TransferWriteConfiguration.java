package external.transfer;

import external.ai.AiJobs;
import io.lettuce.core.SslVerifyMode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "fink.transfer.write.enabled", havingValue = "true")
public class TransferWriteConfiguration {
    // 실제 거래와 FDS가 읽고 쓰는 DB1 컬럼을 현재 연결 계정으로 확인한다.
    private static final String CHECK_DB1 = """
            WITH required(table_name, operation, columns) AS (
                VALUES
                    ('account', 'SELECT', '{account_id,account_no,member_id,created_at}'::text[]),
                    ('account', 'INSERT', '{account_id,account_no,member_id,created_at}'),
                    ('ledger', 'SELECT', '{entry_id,tx_no,account_id,entry_type,amount,balance_after,counterparty_account_no,memo,occurred_at,created_at}'),
                    ('ledger', 'INSERT', '{entry_id,tx_no,account_id,entry_type,amount,balance_after,counterparty_account_no,memo,occurred_at}'),
                    ('transfer', 'SELECT', '{request_id,request_no,account_id,request_type,amount,to_account_no,status,result_tx_no,created_at,processed_at}'),
                    ('transfer', 'INSERT', '{request_no,account_id,request_type,amount,to_account_no,status,created_at}'),
                    ('transfer', 'UPDATE', '{status,result_tx_no,processed_at}'),
                    ('transfer_intent', 'SELECT', '{request_no,member_id,deposit_reference,dispatch_stage,attempts,rejection,fds_failure}'),
                    ('transfer_intent', 'INSERT', '{request_no,member_id,deposit_reference,dispatch_stage}'),
                    ('transfer_intent', 'UPDATE', '{dispatch_stage,attempts,rejection,fds_failure}')
            ), unique_keys(table_name, column_name) AS (
                VALUES ('account', 'account_id'), ('account', 'account_no'),
                       ('ledger', 'entry_id'), ('ledger', 'tx_no'),
                       ('transfer', 'request_no'), ('transfer_intent', 'request_no')
            )
            SELECT NOT pg_is_in_recovery() AND current_setting('transaction_read_only') = 'off'
               AND has_schema_privilege('public', 'USAGE')
               AND NOT EXISTS (
                   SELECT 1 FROM required r
                   CROSS JOIN LATERAL unnest(r.columns) AS c(column_name)
                   LEFT JOIN pg_catalog.pg_attribute a
                     ON a.attrelid = to_regclass('public.' || r.table_name)
                    AND a.attname = c.column_name AND a.attnum > 0 AND NOT a.attisdropped
                   WHERE to_regclass(r.table_name) IS DISTINCT FROM a.attrelid
                      OR NOT COALESCE(has_column_privilege(a.attrelid, a.attnum, r.operation), false)
               )
               AND NOT EXISTS (
                   SELECT 1 FROM unique_keys k
                   WHERE NOT EXISTS (
                       SELECT 1 FROM pg_catalog.pg_index i
                       JOIN pg_catalog.pg_attribute a ON a.attrelid = i.indrelid AND a.attnum = i.indkey[0]
                       WHERE i.indrelid = to_regclass('public.' || k.table_name)
                         AND a.attname = k.column_name AND a.attnotnull
                         AND i.indisunique AND i.indisvalid AND i.indimmediate
                         AND i.indnkeyatts = 1 AND i.indpred IS NULL
                   )
               )
               AND EXISTS (
                   SELECT 1 FROM pg_catalog.pg_attribute a
                   WHERE a.attrelid = to_regclass('public.transfer_intent') AND a.attname = 'attempts'
                     AND a.attnum > 0 AND NOT a.attisdropped AND a.attnotnull AND a.atthasdef
               )
               AND EXISTS (
                   SELECT 1 FROM pg_catalog.pg_attribute a
                   WHERE a.attrelid = to_regclass('public.transfer') AND a.attname = 'request_id'
                     AND a.attnum > 0 AND NOT a.attisdropped
                     AND (a.attidentity <> '' OR (a.atthasdef AND COALESCE(
                         has_sequence_privilege(pg_get_serial_sequence('public.transfer', 'request_id'), 'USAGE, UPDATE'),
                         false)))
               )
               AND EXISTS (
                   SELECT 1 FROM pg_catalog.pg_constraint c
                   WHERE c.conrelid = to_regclass('public.transfer_intent') AND c.contype = 'c'
                     AND position('FDS_HELD' IN pg_get_constraintdef(c.oid)) > 0
               )
            """;

    @Bean
    TransferJournal transferJournal(JdbcTemplate jdbc, TransferRepository repository,
                                    StringRedisTemplate redis, AiJobs jobs,
                                    @Value("${fink.transfer.write.prerequisites-verified:false}") boolean verified) {
        // DB2와 Redis 접근·보관 정책은 서버1에서 전부 검사할 수 없으므로 운영 확인도 명시적으로 받는다.
        if (!verified) throw new IllegalStateException("거래 실행 환경의 사전 확인이 필요합니다");
        if (!jobs.enabled()) throw new IllegalStateException("FDS 작업 Redis 설정이 필요합니다");
        requireSecureRedis(redis);
        requireDb1(jdbc);
        return new TransferJournal(jdbc, repository);
    }

    @Bean
    TransferExecution transferExecution(TransferJournal journal, LedgerClient client, FdsClient riskCheck) {
        client.requireProtectedPayload();
        return new TransferExecution(journal, client, riskCheck);
    }

    // 비밀번호를 확인하지 않은 채 남은 요청을 끝내는 예약 작업 ( 0 이면 자동으로 끝내지 않는다 )
    @Bean
    TransferWaitExpiry transferWaitExpiry(TransferJournal journal,
                                          @Value("${fink.transfer.auth-wait.expire-minutes:30}") long minutes) {
        return new TransferWaitExpiry(journal, minutes);
    }

    private void requireSecureRedis(StringRedisTemplate redis) {
        if (!(redis.getConnectionFactory() instanceof LettuceConnectionFactory lettuce)
                || !lettuce.getClientConfiguration().isUseSsl()
                || lettuce.getClientConfiguration().isStartTls()
                || lettuce.getClientConfiguration().getVerifyMode() != SslVerifyMode.FULL
                || lettuce.getPassword() == null || lettuce.getPassword().isBlank()) {
            throw new IllegalStateException("원장 Redis에 인증과 서버 검증이 포함된 TLS 설정이 필요합니다");
        }
        String reply;
        try {
            reply = redis.execute((RedisCallback<String>) RedisConnection::ping);
        } catch (DataAccessException error) {
            throw new IllegalStateException("인증된 원장 Redis에 연결할 수 없습니다");
        }
        if (!"PONG".equals(reply)) throw new IllegalStateException("원장 Redis 연결 응답을 확인할 수 없습니다");
    }

    private void requireDb1(JdbcTemplate jdbc) {
        Boolean ready;
        try {
            ready = jdbc.queryForObject(CHECK_DB1, Boolean.class);
        } catch (DataAccessException error) {
            throw new IllegalStateException("DB1 거래 스키마와 권한을 확인할 수 없습니다");
        }
        if (!Boolean.TRUE.equals(ready)) {
            throw new IllegalStateException("DB1 거래 스키마, 고유 키, FDS 보류 제약 또는 앱 권한이 준비되지 않았습니다");
        }
    }
}
