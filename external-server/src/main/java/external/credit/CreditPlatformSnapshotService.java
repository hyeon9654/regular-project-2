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
    public record Account(long accountId,String accountState,String frozen,String stateReason,String credentialVersion,Long stateVersion) {
        public Account(long accountId,String accountState,String frozen,String stateReason){this(accountId,accountState,frozen,stateReason,null,null);}
    }
    public record Snapshot(long memberSubject,boolean memberVerified,String source,Instant observedAt,
                           String fds,String explanation,List<Account> accounts,String contactVersion) {
        public Snapshot(long memberSubject,boolean memberVerified,String source,Instant observedAt,String fds,String explanation,List<Account> accounts){this(memberSubject,memberVerified,source,observedAt,fds,explanation,accounts,null);}
    }
    private final Optional<LedgerClient> ledger;
    private final Optional<LedgerQueue> queue;
    private final Optional<IncidentRepository> incidents;
    private CreditFundingClient funding;
    private org.springframework.core.env.Environment environment;
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    void environment(org.springframework.core.env.Environment env){this.environment=env;}
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    void funding(CreditFundingClient client){this.funding=client;}
    private external.transfer.TransferExecution transfers;
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    void transfers(external.transfer.TransferExecution value){this.transfers=value;}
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
                String lifecycle=Boolean.TRUE.equals(row.frozen())?"FROZEN":"UNKNOWN",reason="LIFECYCLE_NOT_PROVIDED_BY_LEDGER";
                String credential=null;Long stateVersion=null;
                if(funding!=null&&funding.enabled()){
                    var state=funding.state(member,row.accountId());
                    if(!(state.get("accountId") instanceof Number id)||id.longValue()!=row.accountId()||!(state.get("memberId") instanceof Number owner)||owner.longValue()!=member||!(state.get("frozen") instanceof Boolean blocked))throw new IllegalStateException();
                    lifecycle=Objects.toString(state.get("lifecycle"),"UNKNOWN");
                    if(!Set.of("ACTIVE","CLOSED","UNKNOWN").contains(lifecycle))throw new IllegalStateException();
                    frozen=blocked?"RESTRICTED":"CLEAR";reason="BANK_LIFECYCLE";
                    credential=Objects.toString(state.get("credentialVersion"),null);
                    stateVersion=state.get("version") instanceof Number version?version.longValue():null;
                }
                accounts.add(new Account(row.accountId(),lifecycle,frozen,reason,credential,stateVersion));
            }
            var summary=incidents.orElseThrow().creditRestrictions(member);
            if(summary==null||summary.getOwnedAccountCount()==null||summary.getMissingStageCount()==null||summary.getUnresolvedCount()==null||summary.getPendingCount()==null)throw new IllegalStateException();
            String expected=ids.stream().map(Object::toString).collect(java.util.stream.Collectors.joining(","));
            // 이체 저장소가 있으면 은행에 보내기 전 비밀번호 확인만 남은 요청은 빼고 센다 ( 돈이 움직일 수 없다 )
            long pending=transfers==null?summary.getPendingCount():transfers.countUnsettled(member);
            boolean complete=summary.getOwnedAccountCount()==ids.size()&&expected.equals(Objects.toString(summary.getOwnedAccountIds(),""))
                &&summary.getMissingStageCount()==0&&summary.getUnresolvedCount()>=0&&summary.getPendingCount()>=0;
            String explanation=!complete?"UNKNOWN":summary.getUnresolvedCount()>0?"RESTRICTED":"CLEAR";
            String fds=!complete?"UNKNOWN":summary.getUnresolvedCount()>0||pending>0?"RESTRICTED":"CLEAR";
            String contact=null;
            if(environment!=null&&profile.profileVersion()!=null&&profile.profileVersion()>0&&profile.phone()!=null&&!profile.phone().isBlank()){
                String configured=environment.getProperty("credit.platform.contact-key-base64","");
                if(!configured.isBlank()){
                    byte[] key=Base64.getDecoder().decode(configured);if(key.length<32)throw new IllegalStateException();
                    var mac=javax.crypto.Mac.getInstance("HmacSHA256");mac.init(new javax.crypto.spec.SecretKeySpec(key,"HmacSHA256"));
                    contact=HexFormat.of().formatHex(mac.doFinal((member+"|"+profile.profileVersion()+"|"+profile.phone()).getBytes(java.nio.charset.StandardCharsets.UTF_8)));
                }
            }
            return new Snapshot(member,true,"FINK_LIVE",observed,fds,explanation,List.copyOf(accounts),contact);
        } catch(Exception e){throw new CreditIdentityClient.Failure(503,"CREDIT_PLATFORM_UNAVAILABLE");}
    }
}
