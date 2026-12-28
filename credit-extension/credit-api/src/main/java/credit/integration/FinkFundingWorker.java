package credit.integration;

import java.math.BigDecimal;
import java.util.*;
import credit.workflow.WorkflowFailure;

/** Recovery protocol only. Actual bank and real-party local booking are unconfigured by default. */
public final class FinkFundingWorker {
    private static final org.slf4j.Logger LOG=org.slf4j.LoggerFactory.getLogger(FinkFundingWorker.class);
    public enum Outcome { NOT_FOUND, UNKNOWN, SUCCEEDED, REJECTED }
    public record Intent(UUID id,UUID party,UUID contract,long account,String kind,BigDecimal amount,String requestNo,String state,int attempts,int reconciliationAttempts){}
    public record Posting(Outcome outcome,String requestNo,UUID party,long account,String kind,BigDecimal amount,String reference,Map<String,Object> proof){
        public Posting(Outcome outcome,String requestNo,UUID party,long account,String kind,BigDecimal amount,String reference){this(outcome,requestNo,party,account,kind,amount,reference,null);}
    }
    public interface Bank { Posting lookup(Intent i);Posting submit(Intent i); }
    public interface Booking { UUID lookup(Intent i);UUID apply(Intent i); }
    /** Production booking must check the current lease INSIDE its financial commit transaction.
     * Implementations also commit the receipt, allocation/reservation and CREDIT_COMMITTED there.
     * The legacy Booking port is retained for explicit protocol unit fixtures only.
     */
    public interface FencedBooking extends Booking {
        UUID commit(UUID token,Intent intent,Posting bankResult);
        default void reconcile(UUID token,Intent intent,Posting bankResult){throw unavailable();}
        default void reject(UUID token,Intent intent,Posting bankResult){throw unavailable();}
        @Override default UUID lookup(Intent i){throw unavailable();}
        @Override default UUID apply(Intent i){throw unavailable();}
    }
    public interface Repository { List<Intent> claim(UUID token);void record(UUID token,Intent i,String state,String bankRef,UUID local,String reason); }
    public interface Policy { void requireReady(Intent i); }
    private final Repository repository;private final Bank bank;private final Booking booking;private final Policy policy;
    public FinkFundingWorker(Repository repository,Bank bank,Booking booking,Policy policy){this.repository=repository;this.bank=bank;this.booking=booking;this.policy=policy;}
    public int runOnce(){UUID token=UUID.randomUUID();var jobs=repository.claim(token);for(var i:jobs)process(token,i);return jobs.size();}
    /** One trace per attempt; the operation id links the attempts of one funding request in the logs. */
    void process(UUID token,Intent intent){
        String previous=org.slf4j.MDC.get("requestId"),trace=UUID.randomUUID().toString();org.slf4j.MDC.put("requestId",trace);
        try{LOG.info("credit_funding outcome=started operation={} state={} requestId={}",intent.id(),intent.state(),trace);advance(token,intent);}
        finally{if(previous==null)org.slf4j.MDC.remove("requestId");else org.slf4j.MDC.put("requestId",previous);}
    }
    private void advance(UUID token,Intent intent){
        String state=intent.state();String reference=null;
        try{
            Posting remote=bank.lookup(intent);
            if(remote.outcome()==Outcome.NOT_FOUND&&state.equals("PREPARED")){
                policy.requireReady(intent);
                // Persist uncertainty BEFORE any outbound side effect. A replacement worker only looks up.
                repository.record(token,intent,"REMOTE_UNKNOWN",null,null,null);state="REMOTE_UNKNOWN";
                remote=bank.submit(intent);
            }
            if(remote.outcome()==Outcome.REJECTED){
                if(booking instanceof FencedBooking fenced)fenced.reject(token,intent,remote);
                else repository.record(token,intent,"REVIEW_REQUIRED",null,null,"REMOTE_REJECTED");
                return;
            }
            if(remote.outcome()!=Outcome.SUCCEEDED){retry(token,intent,state,"REMOTE_UNCONFIRMED");return;}
            if(!matches(intent,remote)){repository.record(token,intent,"REVIEW_REQUIRED",null,null,"REMOTE_MISMATCH");return;}
            reference=remote.reference();
            if(state.equals("CREDIT_COMMITTED")){
                if(booking instanceof FencedBooking fenced)fenced.reconcile(token,intent,remote);
                else repository.record(token,intent,"RECONCILED",reference,null,null);return;
            }
            if(!state.equals("REMOTE_CONFIRMED"))repository.record(token,intent,"REMOTE_CONFIRMED",reference,null,null);
            state="REMOTE_CONFIRMED";
            UUID journal;
            if(booking instanceof FencedBooking fenced)journal=fenced.commit(token,intent,remote);
            else {journal=booking.lookup(intent);if(journal==null)journal=booking.apply(intent);}
            if(journal==null)throw unavailable();
            if(booking instanceof FencedBooking)return; // Financial commit AND state were one transaction, including lease release.
            repository.record(token,intent,"CREDIT_COMMITTED",reference,journal,null);
            state="CREDIT_COMMITTED";
            // A separate lookup pass performs reconciliation; never label a bank response a complete local payment.
            repository.record(token,intent,"CREDIT_COMMITTED",reference,journal,"RECONCILIATION_PENDING");
        }catch(Exception failure){
            String code=failureCode(failure);LOG.warn("credit_funding outcome=unconfirmed operation={} code={} requestId={}",intent.id(),code,org.slf4j.MDC.get("requestId"));
            // Includes lease loss: never resend with a new request number or invent a successful result.
            try{retry(token,intent,state,code);}catch(Exception fenced){/* successor owns recovery */}
        }
    }
    static String failureCode(Throwable failure){
        for(Throwable c=failure;c!=null;c=c.getCause()){
            if(c instanceof WorkflowFailure w)return w.code().matches("[A-Z_]{1,80}")?w.code():"PROCESSING_UNCONFIRMED";
            if(c instanceof java.sql.SQLException q){var matcher=java.util.regex.Pattern.compile("CREDIT_[A-Z_]{1,70}").matcher(Objects.toString(q.getMessage(),""));if(matcher.find())return matcher.group();return "TRANSACTION_UNCONFIRMED";}
        }return "PROCESSING_UNCONFIRMED";
    }
    void retry(UUID token,Intent i,String state,String error){int attempts=state.equals("CREDIT_COMMITTED")?i.reconciliationAttempts():i.attempts();repository.record(token,i,attempts>=3?"REVIEW_REQUIRED":state,null,null,error);}
    static boolean matches(Intent i,Posting p){return Objects.equals(i.requestNo(),p.requestNo())&&Objects.equals(i.party(),p.party())&&i.account()==p.account()&&Objects.equals(i.kind(),p.kind())&&p.amount()!=null&&i.amount().compareTo(p.amount())==0&&p.reference()!=null&&!p.reference().isBlank();}
    public static WorkflowFailure unavailable(){return new WorkflowFailure("FUNDING_ADAPTER_UNAVAILABLE",503);}
    public static Bank unconfiguredBank(){return new Bank(){public Posting lookup(Intent i){throw unavailable();}public Posting submit(Intent i){throw unavailable();}};}
    public static Booking unconfiguredBooking(){return new Booking(){public UUID lookup(Intent i){throw unavailable();}public UUID apply(Intent i){throw unavailable();}};}
}
