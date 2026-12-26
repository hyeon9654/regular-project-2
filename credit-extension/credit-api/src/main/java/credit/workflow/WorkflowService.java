package credit.workflow;

import java.math.BigDecimal;
import java.util.*;
import java.util.function.Supplier;
import org.springframework.dao.DataAccessException;
import org.springframework.transaction.support.TransactionTemplate;

/** Educational workflow, not real-world credit assessment. No caller-supplied roles or member IDs. */
public final class WorkflowService {
    final WorkflowStore store;
    final TransactionTemplate tx;
    private final BigDecimal cap,rate;
    public WorkflowService(WorkflowStore store,TransactionTemplate tx,BigDecimal cap,BigDecimal rate) {
        this.store=store; this.tx=tx; this.cap=cap; this.rate=rate;
        if(cap==null || cap.compareTo(new BigDecimal("500000"))<0 || cap.compareTo(new BigDecimal("30000000"))>0
            || cap.remainder(new BigDecimal("100000")).signum()!=0 || rate==null || rate.signum()<0
            || rate.compareTo(new BigDecimal("0.12"))>0 || rate.scale()>12) throw new IllegalArgumentException("Invalid educational configuration");
    }
    public Map<String,Object> submit(UUID actor,BigDecimal amount,int paymentDay) {
        return transaction(()->store.one("SELECT * FROM credit.submit_application(?::uuid,?::numeric,?,?::numeric,?::numeric)",actor,amount,paymentDay,cap,rate));
    }
    public List<Map<String,Object>> applications(UUID actor,boolean staff) {
        return staff?store.rows("SELECT * FROM credit.loan_application ORDER BY created_at DESC LIMIT 200"):
            store.rows("SELECT * FROM credit.loan_application WHERE member_id=? ORDER BY created_at DESC LIMIT 200",actor);
    }
    public Map<String,Object> application(UUID actor,UUID id,boolean staff) {
        var a=store.one("SELECT * FROM credit.loan_application WHERE application_id=?",id);
        if(!staff && !actor.toString().equals(a.get("member_id"))) throw new WorkflowFailure("FORBIDDEN",403);
        return a;
    }
    public Map<String,Object> review(UUID staff,UUID id,boolean approve,BigDecimal limit,BigDecimal annualRate,String reason) {
        return transaction(()->store.one("SELECT * FROM credit.review_application(?::uuid,?::uuid,?,?::numeric,?::numeric,?)",staff,id,approve,limit,annualRate,reason));
    }
    public List<Map<String,Object>> history(UUID id) { return store.rows("SELECT * FROM credit.application_review WHERE application_id=? ORDER BY decided_at",id); }
    <T> T transaction(Supplier<T> action) {
        try { return tx.execute(s->action.get()); }
        catch(DataAccessException e) { throw classify(e); }
    }
    static WorkflowFailure classify(DataAccessException e) {
        var allowed=Set.of("FORBIDDEN","APPLICATION_NOT_FOUND","APPLICATION_STATE_CONFLICT","INVALID_INPUT","ACTIVE_CONTRACT_EXISTS",
            "OPEN_APPLICATION_EXISTS","ELIGIBILITY_UNKNOWN","ELIGIBILITY_RESTRICTED","ELIGIBILITY_EXPIRED",
            "TERMS_CHANGED","OTP_REQUIRED","OTP_EXPIRED","OTP_LOCKED","OTP_INVALID","OTP_RESEND_LIMIT","OTP_DELIVERY_FAILED",
            "BILLING_BLOCKED","DELINQUENT","CLOSING","CLOSURE_OBLIGATIONS","EXTENSION_NOT_ELIGIBLE","EXTENSION_STATE_CONFLICT","RATE_DATE_REJECTED",
            "IDEMPOTENCY_CONFLICT","EXCEEDS_TOTAL_DEBT","INSUFFICIENT_CASH","PRIORITY_DEBT_PRESENT","REPAYMENT_CLEARANCE_REQUIRED","INVALID_PAYOUT_ACCOUNT","CONTRACT_NOT_ACTIVE","CONTRACT_OWNER_MISMATCH");
        for(Throwable c=e;c!=null;c=c.getCause()) if(c instanceof java.sql.SQLException sql) {
            String first=Objects.toString(sql.getMessage(),"").split("[\\r\\n]",2)[0].replace("ERROR: ","");
            if(first.startsWith("CREDIT_") && allowed.contains(first.substring(7))) {
                String code=first.substring(7);
                return new WorkflowFailure(code,code.equals("FORBIDDEN")?403:code.equals("APPLICATION_NOT_FOUND")?404:
                    code.equals("INVALID_INPUT")?400:code.contains("EXISTS")||code.contains("CONFLICT")?409:422);
            }
            if(sql.getSQLState()!=null && sql.getSQLState().startsWith("23")) return new WorkflowFailure("INVALID_INPUT",400);
        }
        return new WorkflowFailure("WORKFLOW_TEMPORARILY_FAILED",503);
    }
}
