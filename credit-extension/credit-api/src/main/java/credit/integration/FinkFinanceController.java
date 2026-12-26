package credit.integration;

import credit.identity.*;
import credit.workflow.WorkflowFailure;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

/** Operational identity/ownership reads only. Never calls local-demo workflow or payment functions. */
@RestController @Profile("fink-bridge") @RequestMapping("/internal/fink/credit")
public final class FinkFinanceController {
    private final FinkIdentityAccess actors;private final JdbcTemplate jdbc;
    public FinkFinanceController(FinkIdentityAccess actors,JdbcTemplate jdbc){this.actors=actors;this.jdbc=jdbc;}
    void ready(){if(jdbc.queryForObject("SELECT to_regclass('credit.fink_party') IS NOT NULL",Boolean.class)!=Boolean.TRUE)throw new WorkflowFailure("INTEGRATION_SCHEMA_NOT_READY",503);}
    @PostMapping("/customer/party") public Map<String,UUID> enroll(){var id=actors.customer();ready();return Map.of("partyId",jdbc.queryForObject("SELECT credit.enroll_fink_party(?::uuid)",UUID.class,id));}
    @GetMapping("/customer/contracts") public List<Map<String,Object>> contracts(){var actor=actors.customer();ready();return jdbc.queryForList("SELECT c.*,c.agreed_limit-c.used_principal AS available_limit FROM credit.loan_contract c JOIN credit.fink_contract_binding b USING(contract_id) JOIN credit.fink_party p ON p.identity_id=b.identity_id JOIN credit.test_member m ON m.member_id=c.member_id WHERE b.identity_id=? AND c.member_id=b.identity_id AND NOT m.is_test ORDER BY c.created_at DESC",actor);}
    Map<String,Object> owned(UUID id){
        var actor=actors.customer();ready();
        var rows=jdbc.queryForList("SELECT c.*,c.agreed_limit-c.used_principal AS available_limit FROM credit.loan_contract c JOIN credit.fink_contract_binding b USING(contract_id) JOIN credit.test_member m ON m.member_id=c.member_id WHERE c.contract_id=? AND b.identity_id=? AND c.member_id=b.identity_id AND NOT m.is_test",id,actor);
        if(rows.size()!=1)throw new WorkflowFailure("CONTRACT_NOT_FOUND",404);return rows.get(0);
    }
    @GetMapping("/customer/contracts/{id}") public Map<String,Object> contract(@PathVariable UUID id){return owned(id);}
    @GetMapping("/customer/contracts/{id}/{section}") public List<Map<String,Object>> detail(@PathVariable UUID id,@PathVariable String section){
        owned(id);String sql=switch(section){
            case "invoices"->"SELECT * FROM credit.invoice_balance WHERE contract_id=? ORDER BY due_date";
            case "payments"->"SELECT * FROM credit.finance_payment WHERE contract_id=? ORDER BY executed_at";
            case "rates"->"SELECT * FROM credit.contract_rate_history WHERE contract_id=? ORDER BY effective_date";
            case "daily-interest"->"SELECT * FROM credit.daily_interest WHERE contract_id=? ORDER BY business_date DESC LIMIT 400";
            case "analyses"->"SELECT job_id,as_of,status,model_version,band,result,error_code FROM credit.analysis_job WHERE contract_id=? ORDER BY created_at DESC LIMIT 100";
            default->throw new WorkflowFailure("RESOURCE_NOT_FOUND",404);};
        return jdbc.queryForList(sql,id);
    }
    @GetMapping("/staff/contracts") public List<Map<String,Object>> staffContracts(){actors.staff();ready();return jdbc.queryForList("SELECT c.* FROM credit.loan_contract c JOIN credit.fink_contract_binding b USING(contract_id) JOIN credit.test_member m ON m.member_id=c.member_id WHERE NOT m.is_test AND c.member_id=b.identity_id ORDER BY c.created_at DESC LIMIT 200");}
    @PostMapping("/staff/applications/{id}/decision") public Map<String,Object> decide(@PathVariable UUID id){actors.approvingStaff();throw FinkPlatformBoundary.unavailable();}
    @PostMapping("/customer/applications") public Map<String,Object> apply(){actors.customer();throw FinkPlatformBoundary.unavailable();}
    @PostMapping({"/customer/contracts/{id}/drawdowns","/customer/contracts/{id}/payments","/customer/contracts/{id}/activate","/customer/contracts/{id}/otp"})
    public Map<String,Object> blockedMoney(@PathVariable UUID id){owned(id);throw FinkPlatformBoundary.unavailable();}
}
