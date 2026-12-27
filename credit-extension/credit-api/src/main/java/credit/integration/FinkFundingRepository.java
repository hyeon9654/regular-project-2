package credit.integration;
import java.util.*;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import org.springframework.jdbc.core.JdbcTemplate;

/** Each function invocation is a short DB transaction; no network call holds these row locks. */
public final class FinkFundingRepository implements FinkFundingWorker.Repository {
    private final JdbcTemplate jdbc;
    public FinkFundingRepository(JdbcTemplate jdbc){this.jdbc=jdbc;}
    public Map<String,Object> reserve(UUID actor,UUID contract,String kind,BigDecimal amount,long account,String key,Instant observed,boolean cleared,Instant expires){return jdbc.queryForMap("SELECT * FROM credit.reserve_fink_funding(?::uuid,?::uuid,?,?::numeric,?,?,?::timestamptz,?,?::timestamptz)",actor,contract,kind,amount,account,key,observed.toString(),cleared,expires.toString());}
    public List<FinkFundingWorker.Intent> claim(UUID token){return jdbc.query("SELECT * FROM credit.claim_fink_funding(?::uuid,10)",(r,n)->new FinkFundingWorker.Intent(r.getObject("intent_id",UUID.class),r.getObject("identity_id",UUID.class),r.getObject("contract_id",UUID.class),r.getLong("external_account_id"),r.getString("kind"),r.getBigDecimal("amount"),r.getString("request_no"),r.getString("state"),r.getInt("attempts"),r.getInt("reconcile_attempts")),token);}
    public void record(UUID token,FinkFundingWorker.Intent i,String state,String ref,UUID local,String reason){jdbc.queryForObject("SELECT credit.record_fink_funding(?::uuid,?::uuid,?,?,?::uuid,?)",Object.class,token,i.id(),state,ref,local,reason);}
}
