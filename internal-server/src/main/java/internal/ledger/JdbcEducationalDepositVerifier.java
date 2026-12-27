package internal.ledger;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.regex.Pattern;

@Component
@ConditionalOnProperty(name = "fink.ledger.deposit.educational.enabled", havingValue = "true")
class JdbcEducationalDepositVerifier implements LedgerDepositVerifier {
    private static final Pattern REFERENCE = Pattern.compile("[0-9a-f]{32}");
    private final JdbcTemplate jdbc;

    JdbcEducationalDepositVerifier(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public String findApprovedChannel(String reference, Long memberId, Long accountId, BigDecimal amount) {
        if (reference == null || !REFERENCE.matcher(reference).matches()) {
            return null;
        }
        Boolean approved = jdbc.queryForObject("""
                SELECT EXISTS (
                    SELECT 1 FROM public.educational_deposit_approval
                    WHERE reference_hash = public.digest(CAST(? AS text), 'sha256')
                      AND member_id = ? AND account_id = ? AND amount = ?
                      AND expires_at > clock_timestamp()
                )
                """, Boolean.class, reference, memberId, accountId, amount);
        // 승인 조회와 원장 기록은 같은 SERIALIZABLE 트랜잭션으로 실행된다.
        // ledger_request_link의 고유 참조번호가 커밋될 때 승인이 소비된다.
        return Boolean.TRUE.equals(approved) ? "EDUCATIONAL" : null;
    }
}
