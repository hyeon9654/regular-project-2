package credit.integration;

import credit.identity.FinkIdentityAccess;
import credit.interest.DailyInterestService;
import credit.workflow.WorkflowFailure;
import java.util.*;
import java.time.*;
import java.math.BigDecimal;
import java.sql.Date;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.core.env.Environment;
import tools.jackson.databind.json.JsonMapper;

/** Real-party orchestration. Existing SQL owns calculation/rounding; no test cash or fixture eligibility. */
public final class FinkLiveFinanceService {
    private final JdbcTemplate jdbc;private final TransactionTemplate tx;private final FinkIdentityAccess actors;
    private final FinkPlatformClient platform;private final FinkBankBooking bank;private final Clock clock;private final Environment env;
    private final DailyInterestService daily;private final JsonMapper json=JsonMapper.builder().build();
    public FinkLiveFinanceService(JdbcTemplate j,DataSourceTransactionManager m,FinkIdentityAccess a,FinkPlatformClient p,FinkBankBooking b,Clock clock,Environment env){jdbc=j;tx=new TransactionTemplate(m);actors=a;platform=p;bank=b;this.clock=clock.withZone(ZoneId.of("Asia/Seoul"));this.env=env;daily=new DailyInterestService(j,tx,this.clock);}
    void enabled(){if(!"true".equals(env.getProperty("credit.funding.enabled","false")))throw FinkFundingWorker.unavailable();}
    Map<String,Object> owned(UUID actor,UUID cid){var rows=jdbc.queryForList("SELECT c.*,credit.effective_maturity(c.contract_id) AS effective_maturity FROM credit.loan_contract c JOIN credit.fink_bank_account b USING(contract_id) WHERE c.contract_id=? AND c.member_id=?",cid,actor);if(rows.size()!=1)throw new WorkflowFailure("CONTRACT_NOT_FOUND",404);return rows.get(0);}
    Map<String,Object> snapshot(UUID actor){long subject=jdbc.queryForObject("SELECT credit.fink_customer_subject(?::uuid)",Long.class,actor);return platform.snapshot(subject);}
    public Map<String,Object> activate(UUID cid,UUID challenge,UUID conditions){enabled();var actor=actors.customer();var s=snapshot(actor);return tx.execute(x->jdbc.queryForMap("SELECT * FROM credit.activate_live_contract(?::uuid,?::uuid,?::uuid,?::uuid,?::jsonb,?::timestamptz)",actor,cid,challenge,conditions,json.writeValueAsString(s),actors.identity().expiresAt().toString()));}
    public Map<String,Object> prepare(UUID cid,String kind,BigDecimal amount,String key){enabled();return prepareFor(actors.customer(),cid,kind,amount,key,actors.identity().expiresAt());}
    Map<String,Object> prepareFor(UUID actor,UUID cid,String kind,BigDecimal amount,String key,Instant expires){
        owned(actor,cid);
        var old=jdbc.queryForList("SELECT intent_id,contract_id,amount FROM credit.fink_funding_intent WHERE identity_id=? AND kind=? AND request_key=?",actor,kind,key);
        if(!old.isEmpty()){
            var r=old.get(0);if(!cid.equals(r.get("contract_id"))||(!kind.equals("AUTO_INTEREST")&&(amount==null||amount.compareTo((BigDecimal)r.get("amount"))!=0)))throw new WorkflowFailure("IDEMPOTENCY_CONFLICT",409);
            return result(actor,(UUID)r.get("intent_id"));
        }
        prepareFinance(cid);var s=snapshot(actor);
        var r=tx.execute(x->jdbc.queryForMap("SELECT * FROM credit.prepare_live_funding(?::uuid,?::uuid,?,?::numeric,?,?::jsonb,?::timestamptz)",actor,cid,kind,amount,key,json.writeValueAsString(s),expires.toString()));
        return result(actor,(UUID)r.get("intent_id"));
    }
    public Map<String,Object> result(UUID id){return result(actors.customer(),id);}
    Map<String,Object> result(UUID actor,UUID id){
        var rows=jdbc.queryForList("SELECT intent_id,contract_id,kind,request_no,state,amount,external_account_id,remote_reference,local_journal_id,last_error FROM credit.fink_funding_intent WHERE intent_id=? AND identity_id=?",id,actor);
        if(rows.size()!=1)throw new WorkflowFailure("FUNDING_NOT_FOUND",404);
        var out=new LinkedHashMap<String,Object>();out.put("intent",rows.get(0));out.put("command",bank.command(id));
        var authorization=jdbc.queryForMap("SELECT auth_ready,to_timestamp((payload->>'expiresEpoch')::bigint)<=clock_timestamp() AS expired FROM credit.fink_funding_command WHERE intent_id=?",id);
        out.put("authorizationReady",authorization.get("auth_ready"));out.put("authorizationExpired",authorization.get("expired"));
        out.put("executionEnabled","true".equals(env.getProperty("credit.funding.worker-enabled","false")));
        out.put("definitivelyRejected",Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM credit.fink_nonexecution_receipt p JOIN credit.fink_funding_reservation r USING(intent_id) JOIN credit.fink_funding_intent i USING(intent_id) WHERE p.intent_id=? AND r.status='RELEASED' AND i.state='REVIEW_REQUIRED' AND i.remote_reference IS NULL AND i.local_journal_id IS NULL)",Boolean.class,id)));
        var receipts=jdbc.queryForList("SELECT payload::jsonb->>'status' AS status FROM credit.fink_bank_receipt WHERE intent_id=?",id);out.put("bankStatus",receipts.isEmpty()?null:receipts.get(0).get("status"));
        out.put("booking",jdbc.queryForList("SELECT principal_before,principal_after,normal_paid,overdue_paid,principal_paid,borrowed,loan_journal,payment_journal,booked_at FROM credit.fink_booking WHERE intent_id=? AND state='SUCCEEDED'",id));return out;
    }
    public void authorized(UUID id){var actor=actors.customer();tx.execute(s->{jdbc.queryForObject("SELECT credit.live_funding_authorized(?::uuid,?::uuid)",Object.class,actor,id);return null;});}
    public Map<String,Object> mandate(UUID cid,UUID id,BigDecimal ceiling){enabled();var actor=actors.customer();owned(actor,cid);var s=snapshot(actor);var r=tx.execute(x->jdbc.queryForMap("SELECT payload::text,encode(signature,'base64') AS signature,key_id FROM credit.prepare_live_mandate(?::uuid,?::uuid,?::uuid,?::numeric,?::jsonb,?::timestamptz)",actor,cid,id,ceiling,json.writeValueAsString(s),actors.identity().expiresAt().toString()));return Map.of("payload",json.readValue(r.get("payload").toString(),Map.class),"signatureBase64",r.get("signature"),"keyId",r.get("key_id"));}
    public void mandateRegistered(UUID cid,UUID id){var actor=actors.customer();owned(actor,cid);tx.execute(s->{jdbc.queryForObject("SELECT credit.live_mandate_status(?::uuid,?::uuid,?::uuid,'ACTIVE')",Object.class,actor,cid,id);return null;});}
    public Map<String,Object> revoke(UUID cid,UUID id){var actor=actors.customer();owned(actor,cid);return tx.execute(s->json.readValue(jdbc.queryForObject("SELECT credit.live_mandate_revocation(?::uuid,?::uuid,?::uuid)::text",String.class,actor,cid,id),Map.class));}
    public void borrowConsent(UUID cid,boolean yes){var actor=actors.customer();owned(actor,cid);tx.execute(s->{jdbc.queryForObject("SELECT credit.live_borrow_consent(?::uuid,?::uuid,?,?::timestamptz)",Object.class,actor,cid,yes,actors.identity().expiresAt().toString());return null;});}
    public List<Map<String,Object>> extensions(UUID cid){owned(actors.customer(),cid);return jdbc.queryForList("SELECT * FROM credit.contract_extension WHERE contract_id=? ORDER BY created_at DESC",cid);}
    public Map<String,Object> extension(UUID eid){var rows=jdbc.queryForList("SELECT e.* FROM credit.contract_extension e JOIN credit.fink_bank_account b USING(contract_id) WHERE extension_id=? AND member_id=?",eid,actors.customer());if(rows.size()!=1)throw new WorkflowFailure("EXTENSION_NOT_FOUND",404);return rows.get(0);}
    public Map<String,Object> requestExtension(UUID cid){enabled();var actor=actors.customer();owned(actor,cid);prepareFinance(cid);var proof=snapshot(actor);return tx.execute(s->jdbc.queryForMap("SELECT * FROM credit.request_live_extension(?::uuid,?::uuid,?::jsonb,?::timestamptz)",actor,cid,json.writeValueAsString(proof),actors.identity().expiresAt().toString()));}
    public Map<String,Object> decideExtension(UUID eid,boolean yes,BigDecimal rate,String reason){var staff=actors.approvingStaff();
        var e=jdbc.queryForMap("SELECT e.* FROM credit.contract_extension e JOIN credit.fink_bank_account b USING(contract_id) WHERE extension_id=?",eid);
        if(yes){var boundary=new FinkPlatformBoundary(new FinkRestrictionReader(platform,jdbc,clock),clock);long account=jdbc.queryForObject("SELECT external_account_id FROM credit.fink_bank_account WHERE contract_id=?",Long.class,e.get("contract_id"));boundary.requireDrawEligibility((UUID)e.get("member_id"),account);}
        return tx.execute(s->jdbc.queryForMap("SELECT * FROM credit.decide_live_extension(?::uuid,?::uuid,?,?::numeric,?,?,?::timestamptz)",staff,eid,yes,rate,reason,actors.identity().mayApprove(),actors.identity().expiresAt().toString()));
    }
    public void consentExtension(UUID eid,UUID version){extension(eid);var actor=actors.customer();tx.execute(s->{jdbc.queryForObject("SELECT credit.consent_live_extension(?::uuid,?::uuid,?::uuid,?::timestamptz)",Object.class,actor,eid,version,actors.identity().expiresAt().toString());return null;});}
    FinkAgreementService extensionVerifier(){return new FinkAgreementService(jdbc,manager(),actors,platform,null,env,clock);}
    DataSourceTransactionManager manager(){return (DataSourceTransactionManager)tx.getTransactionManager();}
    public Map<String,Object> extensionOtp(UUID eid){var e=extension(eid);var actor=actors.customer();platform.requireSmsReady();var proof=snapshot(actor);UUID challenge=UUID.randomUUID();String code=String.format(Locale.ROOT,"%06d",new java.security.SecureRandom().nextInt(1000000));
        UUID cv=(UUID)e.get("conditions_version");String hash=extensionVerifier().verifierForPurpose("FINK_CREDIT_EXTENSION",actor,eid,cv,"FINK_EXTENSION_V1",challenge,code);
        var end=tx.execute(s->jdbc.queryForObject("SELECT credit.issue_live_extension_otp(?::uuid,?::uuid,?::uuid,?,?::jsonb,?::timestamptz)",java.sql.Timestamp.class,actor,eid,challenge,hash,json.writeValueAsString(proof),actors.identity().expiresAt().toString()));
        try{platform.extensionSms(jdbc.queryForObject("SELECT credit.fink_customer_subject(?::uuid)",Long.class,actor),actor,eid,cv,challenge,code);extensionDelivery(challenge,"SENT");}
        catch(RuntimeException ex){try{extensionDelivery(challenge,"UNKNOWN");}catch(RuntimeException ignored){}throw new WorkflowFailure("OTP_DELIVERY_UNCONFIRMED",503);}
        return Map.of("challengeId",challenge,"expiresAt",end.toInstant());
    }
    void extensionDelivery(UUID challenge,String state){tx.execute(s->{jdbc.queryForObject("SELECT credit.live_extension_delivery(?::uuid,?)",Object.class,challenge,state);return null;});}
    public String verifyExtension(UUID eid,UUID challenge,String code){var e=extension(eid);if(code==null||!code.matches("[0-9]{6}"))throw new WorkflowFailure("INVALID_INPUT",400);var actor=actors.customer();var proof=snapshot(actor);String hash=extensionVerifier().verifierForPurpose("FINK_CREDIT_EXTENSION",actor,eid,(UUID)e.get("conditions_version"),"FINK_EXTENSION_V1",challenge,code);return tx.execute(s->jdbc.queryForObject("SELECT credit.verify_live_extension_otp(?::uuid,?::uuid,?::uuid,?,?::jsonb,?::timestamptz)",String.class,actor,eid,challenge,hash,json.writeValueAsString(proof),actors.identity().expiresAt().toString()));}
    public Map<String,Object> applyExtension(UUID eid,UUID version,UUID challenge){var e=extension(eid);prepareFinance((UUID)e.get("contract_id"));var actor=actors.customer();var proof=snapshot(actor);return tx.execute(s->jdbc.queryForMap("SELECT * FROM credit.apply_live_extension(?::uuid,?::uuid,?::uuid,?::uuid,?::jsonb,?::timestamptz)",actor,eid,version,challenge,json.writeValueAsString(proof),actors.identity().expiresAt().toString()));}
    public Map<String,Object> close(UUID cid){var actor=actors.customer();owned(actor,cid);prepareFinance(cid);tx.execute(s->{jdbc.queryForObject("SELECT credit.request_live_closure(?::uuid,?::uuid,?::timestamptz)",Object.class,actor,cid,actors.identity().expiresAt().toString());return null;});return jdbc.queryForMap("SELECT * FROM credit.contract_closure WHERE contract_id=?",cid);}
    public Map<String,Object> recover(UUID iid,String reason){
        var staff=actors.approvingStaff();var rows=jdbc.queryForList("SELECT intent_id,identity_id,contract_id,external_account_id,kind,amount,request_no,state,attempts,reconcile_attempts FROM credit.fink_funding_intent WHERE intent_id=?",iid);if(rows.size()!=1)throw new WorkflowFailure("FUNDING_NOT_FOUND",404);var r=rows.get(0);
        var intent=new FinkFundingWorker.Intent(iid,(UUID)r.get("identity_id"),(UUID)r.get("contract_id"),((Number)r.get("external_account_id")).longValue(),r.get("kind").toString(),(BigDecimal)r.get("amount"),r.get("request_no").toString(),r.get("state").toString(),((Number)r.get("attempts")).intValue(),((Number)r.get("reconcile_attempts")).intValue());
        if(intent.state().equals("RECONCILED")&&Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM credit.fink_booking WHERE intent_id=? AND state='SUCCEEDED')",Boolean.class,iid)))return Map.of("operationId",iid,"state","RECONCILED");
        var receipt=bank.lookup(intent);if(receipt.outcome()!=FinkFundingWorker.Outcome.SUCCEEDED||receipt.proof()==null)throw new WorkflowFailure("REMOTE_UNCONFIRMED",503);var proof=receipt.proof();
        tx.execute(s->jdbc.queryForObject("SELECT credit.recover_confirmed_live_funding(?::uuid,?::uuid,?,?::timestamptz,?,?,?,?)",UUID.class,staff,iid,actors.identity().mayApprove(),actors.identity().expiresAt().toString(),reason,proof.get("payload"),Base64.getDecoder().decode(proof.get("signatureBase64").toString()),proof.get("keyId")));
        return Map.of("operationId",iid,"state","RECONCILED");
    }
    void tryClose(UUID cid){if(Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM credit.contract_closure r JOIN credit.loan_contract c USING(contract_id) WHERE r.contract_id=? AND r.status='REQUESTED' AND c.used_principal=0 AND EXISTS(SELECT 1 FROM credit.interest_invoice i WHERE i.contract_id=c.contract_id AND i.period_end=r.requested_date+1) AND NOT EXISTS(SELECT 1 FROM credit.invoice_balance b WHERE b.contract_id=c.contract_id AND b.normal_unpaid+b.overdue_unpaid>0))",Boolean.class,cid)))tx.execute(s->{jdbc.queryForObject("SELECT credit.complete_live_closure(?::uuid)",Object.class,cid);return null;});}
    public void prepareFinance(UUID cid){
        var c=jdbc.queryForMap("SELECT c.*,credit.effective_maturity(contract_id) AS effective_maturity FROM credit.loan_contract c JOIN credit.fink_bank_account b USING(contract_id) WHERE contract_id=?",cid);
        LocalDate today=LocalDate.now(clock);
        var missing=jdbc.queryForList("SELECT g::date AS d FROM credit.loan_contract c CROSS JOIN LATERAL generate_series(c.start_date::timestamp,least(?::date-1,coalesce((SELECT requested_date FROM credit.contract_closure WHERE contract_id=c.contract_id),?::date-1))::timestamp,interval '1 day') g WHERE c.contract_id=? AND NOT EXISTS(SELECT 1 FROM credit.daily_interest d WHERE d.contract_id=c.contract_id AND d.business_date=g::date) ORDER BY g LIMIT 400",Date.valueOf(today),Date.valueOf(today),cid);
        for(var r:missing)daily.accrue(cid,((Date)r.get("d")).toLocalDate());
        if(missing.size()==400)throw new WorkflowFailure("RECOVERY_REQUIRED",503);
        for(int i=0;i<400;i++){
            LocalDate start=jdbc.queryForObject("SELECT coalesce(max(period_end),(SELECT start_date FROM credit.loan_contract WHERE contract_id=?)) FROM credit.interest_invoice WHERE contract_id=?",Date.class,cid,cid).toLocalDate();
            LocalDate due=start.withDayOfMonth(((Number)c.get("payment_day")).intValue());if(!due.isAfter(start))due=due.plusMonths(1);
            LocalDate maturity=((Date)c.get("effective_maturity")).toLocalDate();if(!start.isAfter(maturity)&&due.isAfter(maturity.plusDays(1)))due=maturity.plusDays(1);
            var closing=jdbc.queryForList("SELECT requested_date FROM credit.contract_closure WHERE contract_id=?",cid);if(!closing.isEmpty()){var end=((Date)closing.get(0).get("requested_date")).toLocalDate().plusDays(1);if(!start.isBefore(end))return;if(due.isAfter(end))due=end;}
            if(due.isAfter(today)||(due.equals(today)&&LocalTime.now(clock).isBefore(LocalTime.of(0,10))))return;
            Date end=Date.valueOf(due);tx.execute(s->jdbc.queryForMap("SELECT * FROM credit.finalize_interest_invoice(?::uuid,?::date)",cid,end));
        }throw new WorkflowFailure("RECOVERY_REQUIRED",503);
    }
    public void financeTick(){
        if(!"true".equals(env.getProperty("credit.funding.worker-enabled","false")))return;
        LocalDate today=LocalDate.now(clock);LocalTime now=LocalTime.now(clock);
        for(var r:jdbc.queryForList("SELECT c.contract_id,c.member_id FROM credit.loan_contract c JOIN credit.finance_enrollment e USING(contract_id) JOIN credit.fink_bank_account b USING(contract_id) WHERE c.status='ACTIVE' ORDER BY coalesce((SELECT max(finished_at) FROM credit.finance_job j WHERE j.contract_id=c.contract_id),'epoch'::timestamptz),c.contract_id LIMIT 50")){
            UUID cid=(UUID)r.get("contract_id"),actor=(UUID)r.get("member_id");
            if(!now.isBefore(LocalTime.of(0,5)))job(cid,today,"DAILY",()->prepareFinance(cid));
            if(!now.isBefore(LocalTime.of(0,10)))job(cid,today,"RECOVER",()->{prepareFinance(cid);tryClose(cid);});
            if(!now.isBefore(LocalTime.of(9,0)))job(cid,today,"AUTO",()->{
                try{var result=prepareFor(actor,cid,"AUTO_INTEREST",BigDecimal.ZERO,"auto:"+today,clock.instant().plusSeconds(20));
                    var intent=(Map<?,?>)result.get("intent");if(!Set.of("CREDIT_COMMITTED","RECONCILED").contains(intent.get("state")))throw new WorkflowFailure("FUNDING_PENDING",503);
                }catch(org.springframework.dao.DataAccessException e){if(!sqlCode(e).equals("CREDIT_NO_INTEREST_DUE"))throw e;}
            });
            job(cid,today,"STATE",()->tx.execute(s->{
                if(Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM credit.fink_funding_reservation WHERE contract_id=? AND status='HELD')",Boolean.class,cid)))throw new WorkflowFailure("FUNDING_PENDING",503);
                jdbc.queryForObject("SELECT credit.refresh_delinquency(?::uuid)",Object.class,cid);
                jdbc.queryForObject("SELECT credit.finance_notifications(?::uuid,?::date)",Object.class,cid,Date.valueOf(today));return null;
            }));
        }
    }
    void job(UUID cid,LocalDate day,String kind,Runnable action){UUID token=UUID.randomUUID();
        if(!Boolean.TRUE.equals(tx.execute(s->jdbc.queryForObject("SELECT credit.claim_finance_job(?::uuid,?::date,?,?::uuid)",Boolean.class,cid,Date.valueOf(day),kind,token))))return;
        String state="SUCCEEDED",error=null;
        try{action.run();}catch(WorkflowFailure e){state=e.status()>=500?"FAILED":"BLOCKED";error=e.code();}catch(RuntimeException e){state="FAILED";error="FINANCE_UNCONFIRMED";}
        String outcome=state,reason=error;try{tx.execute(s->{jdbc.queryForObject("SELECT credit.finish_finance_job(?::uuid,?::date,?,?::uuid,?,?)",Object.class,cid,Date.valueOf(day),kind,token,outcome,reason);return null;});}catch(RuntimeException ignored){/* successor owns the lease; no financial retry here */}
    }
    public static String sqlCode(Throwable e){for(Throwable c=e;c!=null;c=c.getCause())if(c instanceof java.sql.SQLException q)return Objects.toString(q.getMessage(),"").split("[\\r\\n]",2)[0].replace("ERROR: ","");return "";}
}
