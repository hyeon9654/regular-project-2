package internal.account;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

/** Does not infer lifecycle from account existence; no bank writes or credential hashes returned. */
@Repository
@ConditionalOnProperty(name="fink.ledger.credit.enabled",havingValue="true")
public class CreditAccountStateRepository {
    public record State(long accountId,String lifecycle,UUID credentialVersion,long version){}
    private final JdbcTemplate jdbc;
    public CreditAccountStateRepository(JdbcTemplate jdbc){this.jdbc=jdbc;}
    public State read(long member,long account){
        if(member<=0||account<=0)throw new IllegalArgumentException("Invalid identity");
        var rows=jdbc.query("SELECT * FROM public.credit_read_account_state(?,?)",
            (r,n)->new State(r.getLong(1),Objects.toString(r.getString(2),"UNKNOWN"),r.getObject(3,UUID.class),r.getLong(4)),member,account);
        if(rows.size()!=1)throw new IllegalArgumentException("Account unavailable");
        return rows.get(0);
    }
}
