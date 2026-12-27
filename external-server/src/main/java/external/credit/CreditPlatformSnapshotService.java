package external.credit;

import external.account.dto.AccountSummary;
import external.incident.IncidentRepository;
import external.member.dto.MyInfoResponse;
import external.queue.*;
import external.transfer.LedgerClient;
import java.time.Instant;
import java.util.*;
import org.springframework.stereotype.Service;

/** Read-only reuse of the existing profile queue, authoritative account reader and DB1 case history. */
@Service
public class CreditPlatformSnapshotService {
    public record Account(long accountId,String accountState,String frozen,String stateReason) {}
    public record Snapshot(long memberSubject,boolean memberVerified,String source,Instant observedAt,
                           String fds,String explanation,List<Account> accounts) {}
    private final Optional<LedgerClient> ledger;
    private final Optional<LedgerQueue> queue;
    private final Optional<IncidentRepository> incidents;
    public CreditPlatformSnapshotService(Optional<LedgerClient> ledger,Optional<LedgerQueue> queue,Optional<IncidentRepository> incidents){
        this.ledger=ledger;this.queue=queue;this.incidents=incidents;
    }
    public Snapshot read(long member){
        if(member<=0)throw new CreditIdentityClient.Failure(401,"UNAUTHORIZED");
        // Timestamp before the first read: a slow multi-source read cannot artificially refresh old evidence.
        Instant observed=Instant.now();
        try {
            var profile=queue.orElseThrow().ask(QueueTypes.FIND_PROFILE,member,null,MyInfoResponse.class);
            if(profile==null||profile.memberNo()==null||profile.memberNo().isBlank())throw new IllegalStateException();
            List<AccountSummary> owned=ledger.orElseThrow().accounts(member);
            if(owned==null)throw new IllegalStateException();
            var ids=new TreeSet<Long>();var accounts=new ArrayList<Account>();
            for(var row:owned){
                if(row==null||row.accountId()==null||row.accountId()<=0||!ids.add(row.accountId()))throw new IllegalStateException();
                String frozen=row.frozen()==null?"UNKNOWN":row.frozen()?"RESTRICTED":"CLEAR";
                // The current AccountSummary has NO lifecycle/closure field. Existence is not proof of ACTIVE.
                accounts.add(new Account(row.accountId(),Boolean.TRUE.equals(row.frozen())?"FROZEN":"UNKNOWN",frozen,"LIFECYCLE_NOT_PROVIDED_BY_LEDGER"));
            }
            var summary=incidents.orElseThrow().creditRestrictions(member);
            if(summary==null||summary.getOwnedAccountCount()==null||summary.getMissingStageCount()==null||summary.getUnresolvedCount()==null||summary.getPendingCount()==null)throw new IllegalStateException();
            String expected=ids.stream().map(Object::toString).collect(java.util.stream.Collectors.joining(","));
            boolean complete=summary.getOwnedAccountCount()==ids.size()&&expected.equals(Objects.toString(summary.getOwnedAccountIds(),""))
                &&summary.getMissingStageCount()==0&&summary.getUnresolvedCount()>=0&&summary.getPendingCount()>=0;
            String explanation=!complete?"UNKNOWN":summary.getUnresolvedCount()>0?"RESTRICTED":"CLEAR";
            String fds=!complete?"UNKNOWN":summary.getUnresolvedCount()>0||summary.getPendingCount()>0?"RESTRICTED":"CLEAR";
            return new Snapshot(member,true,"FINK_LIVE",observed,fds,explanation,List.copyOf(accounts));
        } catch(Exception e){throw new CreditIdentityClient.Failure(503,"CREDIT_PLATFORM_UNAVAILABLE");}
    }
}
