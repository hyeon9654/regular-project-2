package credit.integration;

import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import static credit.integration.FinkPlatformBoundary.*;

/** Real transport implementation; never manufactures ACTIVE or refreshes a provider's observedAt. */
public final class FinkRestrictionReader implements AccountAndRestrictionReader {
    private final FinkPlatformClient client;private final JdbcTemplate jdbc;private final Clock clock;
    public FinkRestrictionReader(FinkPlatformClient client,JdbcTemplate jdbc,Clock clock){this.client=client;this.jdbc=jdbc;this.clock=clock;}
    public Evidence read(UUID party,long account){
        try{
            Long subject=jdbc.queryForObject("SELECT credit.fink_customer_subject(?::uuid)",Long.class,party);
            var s=client.snapshot(subject);var observed=Instant.parse(Objects.toString(s.get("observedAt"),""));var now=clock.instant();
            if(!(s.get("memberSubject") instanceof Number n)||n.longValue()!=subject||!Boolean.TRUE.equals(s.get("memberVerified"))||!"FINK_LIVE".equals(s.get("source"))||observed.isAfter(now)||!observed.isAfter(now.minusSeconds(60))||!(s.get("accounts") instanceof List<?> rows)||rows.size()>200)throw unavailable();
            var matches=rows.stream().filter(x->x instanceof Map<?,?> m&&m.get("accountId") instanceof Number a&&a.longValue()==account).toList();if(matches.size()!=1)throw unavailable();
            var a=(Map<?,?>)matches.get(0);
            Boolean overdue=jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM credit.invoice_balance i JOIN credit.loan_contract c USING(contract_id) WHERE c.member_id=? AND i.collection_authorized AND i.effective_due<? AND i.normal_unpaid+i.overdue_unpaid>0)",Boolean.class,party,LocalDate.now(clock.withZone(ZoneId.of("Asia/Seoul"))));
            if(overdue==null)throw unavailable();
            return new Evidence(party,account,Objects.toString(a.get("accountState"),"UNKNOWN"),State.valueOf(Objects.toString(s.get("fds"),"UNKNOWN")),State.valueOf(Objects.toString(a.get("frozen"),"UNKNOWN")),State.valueOf(Objects.toString(s.get("explanation"),"UNKNOWN")),overdue?State.RESTRICTED:State.CLEAR,observed,"FINK_LIVE");
        }catch(Exception ignored){throw unavailable();}
    }
}
