package credit.integration;

import java.time.*;
import java.util.UUID;
import credit.workflow.WorkflowFailure;

/** Read-only platform ports. No guessed HTTP routes, credentials, FDS decisions or SMS provider calls. */
public final class FinkPlatformBoundary {
    public enum State { CLEAR, RESTRICTED, UNKNOWN }
    public record Evidence(UUID party,long account,String accountState,State fds,State frozen,State explanation,State delinquency,Instant observedAt,String source){}
    @FunctionalInterface public interface AccountAndRestrictionReader { Evidence read(UUID party,long account); }
    @FunctionalInterface public interface AgreementSender { void send(UUID party,UUID application,UUID version,UUID challenge); }
    public interface FundingPort {
        String submit(UUID upstreamRequest,UUID party,long account,String kind,java.math.BigDecimal amount);
        String lookup(UUID upstreamRequest);
    }
    private final AccountAndRestrictionReader reader;private final Clock clock;
    public FinkPlatformBoundary(AccountAndRestrictionReader reader,Clock clock){this.reader=reader;this.clock=clock;}
    public Evidence requireDrawEligibility(UUID party,long account){
        final Evidence e;try{e=reader.read(party,account);}catch(Exception failure){throw unavailable();}
        Instant now=clock.instant();
        if(e==null||!party.equals(e.party())||account!=e.account()||!"FINK_LIVE".equals(e.source())||e.observedAt()==null||e.observedAt().isAfter(now)||!e.observedAt().isAfter(now.minusSeconds(60)))throw unavailable();
        if(!"ACTIVE".equals(e.accountState())||e.fds()!=State.CLEAR||e.frozen()!=State.CLEAR||e.explanation()!=State.CLEAR||e.delinquency()!=State.CLEAR)throw new WorkflowFailure("PLATFORM_RESTRICTED",403);
        return e;
    }
    public Evidence requireRepaymentFunds(UUID party,long account){
        final Evidence e;try{e=reader.read(party,account);}catch(Exception failure){throw unavailable();}
        var now=clock.instant();
        if(e==null||!party.equals(e.party())||account!=e.account()||!"FINK_LIVE".equals(e.source())||e.observedAt()==null||e.observedAt().isAfter(now)||!e.observedAt().isAfter(now.minusSeconds(60))||e.fds()==null||e.explanation()==null||e.delinquency()==null||e.fds()==State.UNKNOWN||e.explanation()==State.UNKNOWN||e.delinquency()==State.UNKNOWN)throw unavailable();
        // Repayment need not clear delinquency/FDS, but cannot take frozen/closed/unknown funds.
        if(!"ACTIVE".equals(e.accountState())||e.frozen()!=State.CLEAR)throw new WorkflowFailure("FUNDING_ACCOUNT_RESTRICTED",403);
        return e;
    }
    public static WorkflowFailure unavailable(){return new WorkflowFailure("PLATFORM_DEPENDENCY_UNAVAILABLE",503);}
    public static AccountAndRestrictionReader unconfiguredReader(){return (party,account)->{throw unavailable();};}
    public static AgreementSender unconfiguredSms(){return (p,a,v,c)->{throw unavailable();};}
    public static FundingPort unconfiguredFunding(){return new FundingPort(){public String submit(UUID r,UUID p,long a,String k,java.math.BigDecimal m){throw unavailable();}public String lookup(UUID r){throw unavailable();}};}
}
