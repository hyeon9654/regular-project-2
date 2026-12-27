package credit.integration;

import credit.identity.*;
import credit.workflow.WorkflowFailure;
import java.util.*;
import java.math.BigDecimal;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

/** Operational identity/ownership reads only. Never calls local-demo workflow or payment functions. */
@RestController @Profile("fink-bridge") @RequestMapping("/internal/fink/credit")
public final class FinkFinanceController {
    public record Application(BigDecimal requestedLimit,Integer paymentDay,Long accountId,Map<String,Object> snapshot){}
    public record Decision(Boolean approve,BigDecimal approvedLimit,BigDecimal approvedRate,String reason,Map<String,Object> snapshot){}
    private final FinkIdentityAccess actors;private final JdbcTemplate jdbc;private final FinkApplicationService applications;
    public FinkFinanceController(FinkIdentityAccess actors,JdbcTemplate jdbc){this(actors,jdbc,null);}
    @Autowired public FinkFinanceController(FinkIdentityAccess actors,JdbcTemplate jdbc,FinkApplicationService applications){this.actors=actors;this.jdbc=jdbc;this.applications=applications;}
    void ready(){if(!Boolean.TRUE.equals(jdbc.queryForObject("SELECT to_regclass('credit.fink_application_binding') IS NOT NULL",Boolean.class)))throw new WorkflowFailure("INTEGRATION_SCHEMA_NOT_READY",503);}
    @PostMapping("/customer/party") public Map<String,UUID> enroll(){var id=actors.customer();ready();return Map.of("partyId",jdbc.queryForObject("SELECT credit.enroll_fink_party(?::uuid)",UUID.class,id));}
    @GetMapping("/customer/contracts") public List<Map<String,Object>> contracts(){var actor=actors.customer();ready();return jdbc.queryForList("SELECT c.*,b.dates_provisional,(SELECT external_account_id FROM credit.fink_bank_account WHERE contract_id=c.contract_id) AS external_account_id,(SELECT annual_rate FROM credit.contract_rate_history WHERE contract_id=c.contract_id AND effective_date<=(clock_timestamp() AT TIME ZONE 'Asia/Seoul')::date ORDER BY effective_date DESC LIMIT 1) AS applied_annual_rate,greatest(0,c.agreed_limit-c.used_principal-coalesce((SELECT sum(r.amount) FROM credit.fink_funding_reservation r WHERE r.contract_id=c.contract_id AND r.status='HELD' AND r.kind IN('DRAW','AUTO_INTEREST')),0)) AS available_limit,coalesce((SELECT sum(r.amount) FROM credit.fink_funding_reservation r WHERE r.contract_id=c.contract_id AND r.status='HELD' AND r.kind IN('DRAW','AUTO_INTEREST')),0) AS reserved_limit FROM credit.loan_contract c JOIN credit.fink_contract_binding b USING(contract_id) JOIN credit.party p ON p.party_id=c.member_id WHERE b.identity_id=? AND c.member_id=b.identity_id AND p.source='FINK' ORDER BY c.created_at DESC",actor);}
    Map<String,Object> owned(UUID id){
        var actor=actors.customer();ready();
        var rows=jdbc.queryForList("SELECT c.*,b.dates_provisional,(SELECT external_account_id FROM credit.fink_bank_account WHERE contract_id=c.contract_id) AS external_account_id,(SELECT annual_rate FROM credit.contract_rate_history WHERE contract_id=c.contract_id AND effective_date<=(clock_timestamp() AT TIME ZONE 'Asia/Seoul')::date ORDER BY effective_date DESC LIMIT 1) AS applied_annual_rate,greatest(0,c.agreed_limit-c.used_principal-coalesce((SELECT sum(r.amount) FROM credit.fink_funding_reservation r WHERE r.contract_id=c.contract_id AND r.status='HELD' AND r.kind IN('DRAW','AUTO_INTEREST')),0)) AS available_limit,coalesce((SELECT sum(r.amount) FROM credit.fink_funding_reservation r WHERE r.contract_id=c.contract_id AND r.status='HELD' AND r.kind IN('DRAW','AUTO_INTEREST')),0) AS reserved_limit,credit.effective_maturity(c.contract_id) AS effective_maturity,(SELECT status FROM credit.contract_closure WHERE contract_id=c.contract_id) AS closure_status FROM credit.loan_contract c JOIN credit.fink_contract_binding b USING(contract_id) JOIN credit.party p ON p.party_id=c.member_id WHERE c.contract_id=? AND b.identity_id=? AND c.member_id=b.identity_id AND p.source='FINK'",id,actor);
        if(rows.size()!=1)throw new WorkflowFailure("CONTRACT_NOT_FOUND",404);
        rows.get(0).put("calculated_interest_total",jdbc.queryForObject("SELECT sum(amount) FROM credit.daily_interest WHERE contract_id=? AND business_date<=(clock_timestamp() AT TIME ZONE 'Asia/Seoul')::date",BigDecimal.class,id));
        return rows.get(0);
    }
    @GetMapping("/customer/contracts/{id}") public Map<String,Object> contract(@PathVariable UUID id){return owned(id);}
    @GetMapping("/customer/contracts/{id}/{section}") public List<Map<String,Object>> detail(@PathVariable UUID id,@PathVariable String section){
        owned(id);return section(id,section);
    }
    List<Map<String,Object>> section(UUID id,String section){String sql=switch(section){
            case "invoices"->"SELECT * FROM credit.invoice_balance WHERE contract_id=? ORDER BY due_date";
            case "payments"->"SELECT b.intent_id AS payment_id,b.*,i.kind,i.request_no,i.request_key,i.amount AS requested,r.payload::jsonb->>'status' AS bank_status FROM credit.fink_booking b JOIN credit.fink_funding_intent i USING(intent_id) JOIN credit.fink_bank_receipt r USING(intent_id) WHERE b.contract_id=? AND i.kind<>'DRAW' ORDER BY b.booked_at";
            case "transactions"->"SELECT i.intent_id,i.kind,i.amount,i.request_no,i.state,i.created_at,i.last_error,b.principal_after,b.normal_paid,b.overdue_paid,b.principal_paid,b.borrowed,b.loan_journal,b.payment_journal,r.payload::jsonb->>'status' AS bank_status FROM credit.fink_funding_intent i LEFT JOIN credit.fink_booking b USING(intent_id) LEFT JOIN credit.fink_bank_receipt r USING(intent_id) WHERE i.contract_id=? ORDER BY i.created_at DESC LIMIT 200";
            case "rates"->"SELECT * FROM credit.contract_rate_history WHERE contract_id=? ORDER BY effective_date";
            case "daily-interest"->"SELECT * FROM credit.daily_interest WHERE contract_id=? ORDER BY business_date DESC LIMIT 400";
            case "analyses"->"SELECT job_id,as_of,status,model_version,band,result::text AS result,error_code FROM credit.analysis_job WHERE contract_id=? ORDER BY created_at DESC LIMIT 100";
            case "extensions"->"SELECT * FROM credit.contract_extension WHERE contract_id=? ORDER BY created_at DESC";
            case "mandates"->"SELECT mandate_id,state,(payload->>'ceiling')::numeric AS ceiling,to_timestamp((payload->>'startsEpoch')::bigint) AS starts_at,to_timestamp((payload->>'endsEpoch')::bigint) AS ends_at FROM credit.fink_debit_mandate WHERE contract_id=? ORDER BY created_at DESC";
            default->throw new WorkflowFailure("RESOURCE_NOT_FOUND",404);};
        return jdbc.queryForList(sql,id);
    }
    @GetMapping("/customer/contracts/{id}/interest-credit-consent") public Map<String,Object> consentStatus(@PathVariable UUID id){owned(id);return Map.of("enabled",Boolean.TRUE.equals(jdbc.queryForObject("SELECT coalesce((SELECT enabled FROM credit.fink_interest_credit_consent WHERE contract_id=? ORDER BY recorded_at DESC,consent_id DESC LIMIT 1),false)",Boolean.class,id)));}
    @GetMapping("/staff/contracts/{id}") public Map<String,Object> staffContract(@PathVariable UUID id){actors.staff();ready();var rows=jdbc.queryForList("SELECT c.*,credit.effective_maturity(c.contract_id) AS effective_maturity,greatest(0,c.agreed_limit-c.used_principal-coalesce((SELECT sum(r.amount) FROM credit.fink_funding_reservation r WHERE r.contract_id=c.contract_id AND r.status='HELD' AND r.kind IN('DRAW','AUTO_INTEREST')),0)) AS available_limit,coalesce((SELECT sum(r.amount) FROM credit.fink_funding_reservation r WHERE r.contract_id=c.contract_id AND r.status='HELD' AND r.kind IN('DRAW','AUTO_INTEREST')),0) AS reserved_limit FROM credit.loan_contract c JOIN credit.fink_contract_binding b USING(contract_id) WHERE c.contract_id=?",id);if(rows.isEmpty())throw new WorkflowFailure("CONTRACT_NOT_FOUND",404);return rows.get(0);}
    @GetMapping("/staff/contracts/{id}/{section}") public List<Map<String,Object>> staffSection(@PathVariable UUID id,@PathVariable String section){staffContract(id);return section(id,section);}
    @GetMapping("/staff/contracts") public List<Map<String,Object>> staffContracts(){actors.staff();ready();return jdbc.queryForList("SELECT c.*,b.dates_provisional FROM credit.loan_contract c JOIN credit.fink_contract_binding b USING(contract_id) JOIN credit.party p ON p.party_id=c.member_id WHERE p.source='FINK' AND c.member_id=b.identity_id ORDER BY c.created_at DESC LIMIT 200");}
    @PostMapping("/staff/applications/{id}/decision") public Map<String,Object> decide(@PathVariable UUID id,@RequestBody(required=false) Decision body){actors.approvingStaff();if(applications==null)throw FinkPlatformBoundary.unavailable();ready();return applications.review(id,body);}
    @PostMapping("/customer/applications") public Map<String,Object> apply(@RequestBody(required=false) Application body){actors.customer();if(applications==null)throw FinkPlatformBoundary.unavailable();ready();return applications.submit(body);}
    @GetMapping("/customer/applications") public List<Map<String,Object>> customerApplications(){var actor=actors.customer();ready();return jdbc.queryForList(applicationSql()+" WHERE a.member_id=? ORDER BY a.created_at DESC LIMIT 200",actor);}
    @GetMapping("/staff/applications") public List<Map<String,Object>> staffApplications(){actors.staff();ready();return jdbc.queryForList(applicationSql()+" ORDER BY a.created_at DESC LIMIT 200");}
    String applicationSql(){return "SELECT * FROM credit.fink_application_overview a";}
    Map<String,Object> application(UUID id,boolean staff){
        var actor=staff?actors.staff():actors.customer();ready();
        var rows=staff?jdbc.queryForList(applicationSql()+" WHERE a.application_id=?",id):jdbc.queryForList(applicationSql()+" WHERE a.application_id=? AND a.member_id=?",id,actor);
        if(rows.size()!=1)throw new WorkflowFailure("APPLICATION_NOT_FOUND",404);return rows.get(0);
    }
    @GetMapping("/customer/applications/{id}") public Map<String,Object> customerApplication(@PathVariable UUID id){return application(id,false);}
    @GetMapping("/staff/applications/{id}") public Map<String,Object> staffApplication(@PathVariable UUID id){return application(id,true);}
    @GetMapping("/customer/applications/{id}/reviews") public List<Map<String,Object>> customerReviews(@PathVariable UUID id){application(id,false);return jdbc.queryForList("SELECT * FROM credit.application_review WHERE application_id=? ORDER BY decided_at",id);}
    @GetMapping("/staff/applications/{id}/reviews") public List<Map<String,Object>> staffReviews(@PathVariable UUID id){application(id,true);return jdbc.queryForList("SELECT * FROM credit.application_review WHERE application_id=? ORDER BY decided_at",id);}
    @PostMapping("/customer/contracts/{id}/otp")
    public Map<String,Object> blockedMoney(@PathVariable UUID id){owned(id);throw FinkPlatformBoundary.unavailable();}
}
