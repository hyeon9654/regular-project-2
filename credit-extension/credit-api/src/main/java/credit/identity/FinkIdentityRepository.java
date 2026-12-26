package credit.identity;

import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

/** PostgreSQL uniqueness is authoritative; no JVM cache of user/approval state. */
public final class FinkIdentityRepository {
    private final JdbcTemplate jdbc;
    public FinkIdentityRepository(JdbcTemplate jdbc){this.jdbc=jdbc;}
    public UUID resolve(FinkIdentity identity){
        return jdbc.queryForObject("SELECT credit.resolve_fink_identity(?,?)",UUID.class,identity.kind().name(),identity.subject());
    }
}
