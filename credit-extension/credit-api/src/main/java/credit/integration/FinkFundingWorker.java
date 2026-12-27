package credit.integration;

import java.math.BigDecimal;
import java.util.*;
import credit.workflow.WorkflowFailure;

/** Recovery protocol only. Actual bank and real-party local booking are unconfigured by default. */
public final class FinkFundingWorker {
    public enum Outcome { NOT_FOUND, UNKNOWN, SUCCEEDED, REJECTED }
    public record Intent(UUID id,UUID party,UUID contract,long account,String kind,BigDecimal amount,String requestNo,String state,int attempts,int reconciliationAttempts){}
    public record Posting(Outcome outcome,String requestNo,UUID party,long account,String kind,BigDecimal amount,String reference){}
    public interface Bank { Posting lookup(Intent i);Posting submit(Intent i); }
    public interface Booking { UUID lookup(Intent i);UUID apply(Intent i); }
    public interface Repository { List<Intent> claim(UUID token);void record(UUID token,Intent i,String state,String bankRef,UUID local,String reason); }
    public interface Policy { void requireReady(Intent i); }
    private final Repository repository;private final Bank bank;private final Booking booking;private final Policy policy;
    public FinkFundingWorker(Repository repository,Bank bank,Booking booking,Policy policy){this.repository=repository;this.bank=bank;this.booking=booking;this.policy=policy;}
    public int runOnce(){UUID token=UUID.randomUUID();var jobs=repository.claim(token);for(var i:jobs)process(token,i);return jobs.size();}
    void process(UUID token,Intent intent){
        String state=intent.state();String reference=null;
        try{
            Posting remote=bank.lookup(intent);
            if(remote.outcome()==Outcome.NOT_FOUND&&state.equals("PREPARED")){
                policy.requireReady(intent);
                // Persist uncertainty BEFORE any outbound side effect. A replacement worker only looks up.
                repository.record(token,intent,"REMOTE_UNKNOWN",null,null,null);state="REMOTE_UNKNOWN";
                remote=bank.submit(intent);
            }
            if(remote.outcome()==Outcome.REJECTED){repository.record(token,intent,"REVIEW_REQUIRED",null,null,"REMOTE_REJECTED");return;}
            if(remote.outcome()!=Outcome.SUCCEEDED){retry(token,intent,state,"REMOTE_UNCONFIRMED");return;}
            if(!matches(intent,remote)){repository.record(token,intent,"REVIEW_REQUIRED",null,null,"REMOTE_MISMATCH");return;}
            reference=remote.reference();
            if(state.equals("CREDIT_COMMITTED")){repository.record(token,intent,"RECONCILED",reference,null,null);return;}
            if(!state.equals("REMOTE_CONFIRMED"))repository.record(token,intent,"REMOTE_CONFIRMED",reference,null,null);
            state="REMOTE_CONFIRMED";
            UUID journal=booking.lookup(intent);if(journal==null)journal=booking.apply(intent);
            if(journal==null)throw unavailable();
            repository.record(token,intent,"CREDIT_COMMITTED",reference,journal,null);
            state="CREDIT_COMMITTED";
            // A separate lookup pass performs reconciliation; never label a bank response a complete local payment.
            repository.record(token,intent,"CREDIT_COMMITTED",reference,journal,"RECONCILIATION_PENDING");
        }catch(Exception ignored){
            // Includes lease loss: never resend with a new request number or invent a successful result.
            try{retry(token,intent,state,"PROCESSING_UNCONFIRMED");}catch(Exception fenced){/* successor owns recovery */}
        }
    }
    void retry(UUID token,Intent i,String state,String error){int attempts=state.equals("CREDIT_COMMITTED")?i.reconciliationAttempts():i.attempts();repository.record(token,i,attempts>=3?"REVIEW_REQUIRED":state,null,null,error);}
    static boolean matches(Intent i,Posting p){return Objects.equals(i.requestNo(),p.requestNo())&&Objects.equals(i.party(),p.party())&&i.account()==p.account()&&Objects.equals(i.kind(),p.kind())&&p.amount()!=null&&i.amount().compareTo(p.amount())==0&&p.reference()!=null&&!p.reference().isBlank();}
    public static WorkflowFailure unavailable(){return new WorkflowFailure("FUNDING_ADAPTER_UNAVAILABLE",503);}
    public static Bank unconfiguredBank(){return new Bank(){public Posting lookup(Intent i){throw unavailable();}public Posting submit(Intent i){throw unavailable();}};}
    public static Booking unconfiguredBooking(){return new Booking(){public UUID lookup(Intent i){throw unavailable();}public UUID apply(Intent i){throw unavailable();}};}
}
