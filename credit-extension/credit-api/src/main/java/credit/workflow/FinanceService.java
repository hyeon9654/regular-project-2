package credit.workflow;

import credit.interest.DailyInterestService;
import java.math.BigDecimal;
import java.sql.Date;
import java.time.*;
import java.util.*;
import java.security.SecureRandom;

/** Orchestrates existing transaction functions. Each recovered day commits independently. */
public final class FinanceService {
    final WorkflowService w;final WorkflowStore s;final DailyInterestService daily;final Clock clock;
    final AgreementService agreements;final SmsSender sender;final SecureRandom random=new SecureRandom();
    public FinanceService(WorkflowService w,WorkflowStore s,DailyInterestService daily,Clock clock,AgreementService agreements,SmsSender sender) {
        this.w=w;this.s=s;this.daily=daily;this.clock=clock;this.agreements=agreements;this.sender=sender;
    }
    public Map<String,Object> owned(UUID actor,UUID cid) {
        var c=s.one("SELECT c.*,c.agreed_limit-c.used_principal AS available_limit,credit.effective_maturity(c.contract_id) AS effective_maturity FROM credit.loan_contract c WHERE contract_id=?",cid);
        if(!actor.toString().equals(c.get("member_id"))) throw new WorkflowFailure("FORBIDDEN",403);return c;
    }
    public void prepare(UUID actor,UUID cid) {
        var c=owned(actor,cid);
        w.transaction(()->{s.jdbc.queryForObject("SELECT credit.enable_finance(?::uuid,?::uuid)",Object.class,actor,cid);return null;});
        if(!"ACTIVE".equals(c.get("status"))) return;
        LocalDate today=LocalDate.now(clock);
        var missing=s.rows("SELECT g::date AS d FROM credit.loan_contract c CROSS JOIN LATERAL generate_series(c.start_date::timestamp,"
            +"least(?::date-1,coalesce((SELECT requested_date FROM credit.contract_closure WHERE contract_id=c.contract_id),?::date-1))::timestamp,interval '1 day') g "
            +"WHERE c.contract_id=? AND NOT EXISTS(SELECT 1 FROM credit.daily_interest i WHERE i.contract_id=c.contract_id AND i.business_date=g::date) ORDER BY g LIMIT 400",Date.valueOf(today),Date.valueOf(today),cid);
        for(var row:missing) daily.accrue(cid,LocalDate.parse(row.get("d").toString()));
        if(missing.size()==400) throw new WorkflowFailure("RECOVERY_REQUIRED",503);
        for(int i=0;i<400;i++) {
            LocalDate start=LocalDate.parse(s.one("SELECT coalesce((SELECT max(period_end) FROM credit.interest_invoice WHERE contract_id=c.contract_id),c.start_date) AS d FROM credit.loan_contract c WHERE contract_id=?",cid).get("d").toString());
            int pay=((Number)c.get("payment_day")).intValue();LocalDate due=start.withDayOfMonth(pay);
            if(!due.isAfter(start))due=due.plusMonths(1);
            LocalDate maturity=LocalDate.parse(c.get("effective_maturity").toString());
            if(!start.isAfter(maturity) && due.isAfter(maturity.plusDays(1)))due=maturity.plusDays(1);
            var close=s.rows("SELECT requested_date FROM credit.contract_closure WHERE contract_id=?",cid);
            if(!close.isEmpty()) {
                var end=LocalDate.parse(close.get(0).get("requested_date").toString()).plusDays(1);
                if(!start.isBefore(end))break;if(due.isAfter(end))due=end;
            }
            if(due.isAfter(today) || (due.equals(today)&&LocalTime.now(clock).isBefore(LocalTime.of(0,10))))break;
            LocalDate finalDue=due;
            w.transaction(()->s.one("SELECT * FROM credit.finalize_interest_invoice(?::uuid,?::date)",cid,Date.valueOf(finalDue)));
        }
    }
    public Map<String,Object> payment(UUID actor,UUID cid,String mode,BigDecimal amount,String key) {
        if("PRINCIPAL".equals(mode)) {
            var legacy=s.rows("SELECT operation_id,contract_id,amount,principal_after,available_after,deposit_balance_after,journal_id,executed_at FROM credit.drawdown_operation WHERE member_id=? AND operation_kind='REPAYMENT' AND idempotency_key=? AND status='SUCCEEDED'",actor,key);
            if(!legacy.isEmpty()) { var r=legacy.get(0);owned(actor,cid);if(!cid.toString().equals(r.get("contract_id")) || ((BigDecimal)r.get("amount")).compareTo(amount)!=0)throw new WorkflowFailure("IDEMPOTENCY_CONFLICT",409);return r; }
        }
        // Completed retries must precede today's recovery and changing restrictions.
        var old=s.rows("SELECT * FROM credit.finance_payment WHERE member_id=? AND kind=? AND request_key=?",actor,mode,key);
        if(!old.isEmpty()) {
            var p=old.get(0);owned(actor,cid);
            if(!cid.toString().equals(p.get("contract_id")) || ((BigDecimal)p.get("requested")).compareTo(amount)!=0)throw new WorkflowFailure("IDEMPOTENCY_CONFLICT",409);
            if(!"PROCESSING".equals(p.get("status")))return p;
        }
        if("AUTO".equals(mode) && LocalTime.now(clock).isBefore(LocalTime.of(9,0)))throw new WorkflowFailure("AUTO_PAYMENT_NOT_DUE",422);
        prepare(actor,cid);
        var result=w.transaction(()->s.one("SELECT * FROM credit.pay_finance(?::uuid,?::uuid,?,?::numeric,?)",actor,cid,mode,amount,key));
        state(cid);tryClose(cid);return result;
    }
    public void beforeDraw(UUID actor,UUID cid,String key) {
        if(s.rows("SELECT operation_id FROM credit.drawdown_operation WHERE member_id=? AND operation_kind='DRAWDOWN' AND idempotency_key=? AND status='SUCCEEDED'",actor,key).isEmpty())prepare(actor,cid);
    }
    public void state(UUID cid) { w.transaction(()->{s.jdbc.queryForObject("SELECT credit.refresh_delinquency(?::uuid)",Object.class,cid);return null;}); }
    public void tryClose(UUID cid) {
        Boolean ready=s.jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM credit.contract_closure r JOIN credit.loan_contract c USING(contract_id) WHERE r.contract_id=? AND r.status='REQUESTED' AND c.used_principal=0 "
            +"AND EXISTS(SELECT 1 FROM credit.interest_invoice i WHERE i.contract_id=c.contract_id AND i.period_end=r.requested_date+1) AND NOT EXISTS(SELECT 1 FROM credit.invoice_balance b WHERE b.contract_id=c.contract_id AND b.normal_unpaid+b.overdue_unpaid>0))",Boolean.class,cid);
        if(Boolean.TRUE.equals(ready))w.transaction(()->s.one("SELECT credit.complete_closure(?::uuid) AS result",cid));
    }
    public Map<String,Object> extension(UUID actor,UUID eid) {
        var e=s.one("SELECT * FROM credit.contract_extension WHERE extension_id=?",eid);
        if(!actor.toString().equals(e.get("member_id")))throw new WorkflowFailure("FORBIDDEN",403);return e;
    }
    Map<String,Object> extConsent(UUID actor,UUID eid) {
        var e=extension(actor,eid);return Map.of("conditions_version",e.get("conditions_version"),"terms_version","EXTENSION_V1");
    }
    public Map<String,Object> extensionOtp(UUID actor,UUID eid) {
        return w.transaction(()->{
            UUID challenge=UUID.randomUUID();String code=String.format(Locale.ROOT,"%06d",random.nextInt(1_000_000));
            var hash=agreements.verifierForPurpose("CREDIT_EXTENSION",actor,eid,challenge,extConsent(actor,eid),code);
            var r=s.one("SELECT credit.issue_extension_otp(?::uuid,?::uuid,?::uuid,?) AS expires_at",actor,eid,challenge,hash);
            sender.send(challenge,code);r.put("challenge_id",challenge.toString());return r;
        });
    }
    public Map<String,String> verifyExtension(UUID actor,UUID eid,UUID challenge,String code) {
        String hash=agreements.verifierForPurpose("CREDIT_EXTENSION",actor,eid,challenge,extConsent(actor,eid),code);
        String result=w.transaction(()->s.jdbc.queryForObject("SELECT credit.verify_extension_otp(?::uuid,?::uuid,?::uuid,?)",String.class,actor,eid,challenge,hash));
        if(!"VERIFIED".equals(result))throw new WorkflowFailure(result,422);return Map.of("status","VERIFIED");
    }
    public Map<String,Object> status(UUID actor,UUID cid) {
        var c=owned(actor,cid);prepare(actor,cid);state(cid);
        c.put("debts",s.one("SELECT coalesce(sum(normal_unpaid),0) AS normal_unpaid,coalesce(sum(overdue_unpaid),0) AS overdue_unpaid FROM credit.invoice_balance WHERE contract_id=?",cid));
        c.put("current_rate",s.one("SELECT * FROM credit.contract_rate_history WHERE contract_id=? AND effective_date<=? ORDER BY effective_date DESC LIMIT 1",cid,Date.valueOf(LocalDate.now(clock))));
        c.put("delinquency",s.rows("SELECT * FROM credit.delinquency_episode WHERE contract_id=? ORDER BY started_on",cid));
        return c;
    }
}
