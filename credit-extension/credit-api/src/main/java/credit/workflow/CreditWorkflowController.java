package credit.workflow;

import credit.contract.repository.ContractRepository;
import credit.drawdown.service.DrawdownService;
import credit.drawdown.domain.*;
import credit.repayment.service.RepaymentService;
import credit.repayment.domain.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.web.csrf.CsrfToken;

/** Transport only; financial transactions remain in the existing engines. Local demo profile only. */
@RestController @Profile("local-demo") @RequestMapping("/api/credit")
public class CreditWorkflowController {
    private final DemoActors actors; private final WorkflowService workflow; private final WorkflowStore store;
    private final AgreementService agreements; private final ContractRepository contracts;
    private final DrawdownService drawdowns; private final RepaymentService repayments;
    private final FinanceService finance;
    public CreditWorkflowController(DemoActors actors,WorkflowService workflow,WorkflowStore store,AgreementService agreements,
            ContractRepository contracts,DrawdownService drawdowns,RepaymentService repayments,FinanceService finance) {
        this.actors=actors;this.workflow=workflow;this.store=store;this.agreements=agreements;this.contracts=contracts;this.drawdowns=drawdowns;this.repayments=repayments;
        this.finance=finance;
    }
    public record ApplicationInput(@NotNull BigDecimal requestedLimit,@Min(1) @Max(28) int paymentDay) {}
    public record DecisionInput(@NotNull Boolean approve,BigDecimal approvedLimit,BigDecimal annualRate,@NotBlank @Size(max=1000) String reason) {}
    public record ConsentInput(@NotNull UUID conditionsVersion,@NotBlank String termsVersion,@AssertTrue boolean agree) {}
    public record OtpInput(@NotNull UUID challengeId,@NotNull @Size(max=32) String code) {}
    public record ActivationInput(@NotNull UUID challengeId,@NotNull UUID conditionsVersion) {}
    public record MoneyInput(@NotNull BigDecimal amount) {}
    private UUID customer() { return actors.require("CREDIT_CUSTOMER"); }
    private UUID staff() { return actors.require("CREDIT_APPROVER"); }
    @GetMapping("/auth") public Map<String,String> identity(org.springframework.security.core.Authentication auth,CsrfToken csrf) {
        return Map.of("username",auth.getName(),"authority",auth.getAuthorities().iterator().next().getAuthority(),"csrfHeader",csrf.getHeaderName(),"csrfToken",csrf.getToken());
    }
    @GetMapping("/terms") public List<Map<String,Object>> terms() { customer();return store.rows("SELECT * FROM credit.agreement_terms WHERE active"); }
    @PostMapping("/applications") public Map<String,Object> submit(@Valid @RequestBody ApplicationInput input) { return workflow.submit(customer(),input.requestedLimit(),input.paymentDay()); }
    @GetMapping("/applications") public List<Map<String,Object>> mine() { return workflow.applications(customer(),false); }
    @GetMapping("/applications/{id}") public Map<String,Object> application(@PathVariable UUID id) { return workflow.application(customer(),id,false); }
    @GetMapping("/applications/{id}/conditions") public Map<String,Object> conditions(@PathVariable UUID id) {
        var a=workflow.application(customer(),id,false);
        if(a.get("conditions_version")==null) throw new WorkflowFailure("APPLICATION_STATE_CONFLICT",409);
        return a;
    }
    @PostMapping("/applications/{id}/consent") public Map<String,Object> consent(@PathVariable UUID id,@Valid @RequestBody ConsentInput input) { return agreements.consent(customer(),id,input.conditionsVersion(),input.termsVersion()); }
    @PostMapping("/applications/{id}/otp") public Map<String,Object> otp(@PathVariable UUID id) { return agreements.request(customer(),id); }
    @PostMapping("/applications/{id}/otp/verify") public Map<String,String> verify(@PathVariable UUID id,@Valid @RequestBody OtpInput input) { return agreements.verify(customer(),id,input.challengeId(),input.code()); }
    @PostMapping("/applications/{id}/activate") public Map<String,Object> activate(@PathVariable UUID id,@Valid @RequestBody ActivationInput input) { var a=customer();var r=agreements.activate(a,id,input.challengeId(),input.conditionsVersion());finance.prepare(a,UUID.fromString(r.get("contract_id").toString()));return r; }
    @GetMapping("/contracts") public List<Map<String,Object>> contracts() { return store.rows("SELECT *,agreed_limit-used_principal AS available_limit,credit.effective_maturity(contract_id) AS effective_maturity FROM credit.loan_contract WHERE member_id=? ORDER BY created_at DESC",customer()); }
    @GetMapping({"/contracts/{id}","/contracts/{id}/available-limit"}) public Map<String,Object> contract(@PathVariable UUID id) {
        UUID actor=customer(); var c=contracts.findById(id).orElseThrow(()->new WorkflowFailure("CONTRACT_NOT_FOUND",404));
        if(!c.memberId().equals(actor)) throw new WorkflowFailure("FORBIDDEN",403);
        return finance.status(actor,id);
    }
    @PostMapping("/contracts/{id}/drawdowns") public DrawdownResult draw(@PathVariable UUID id,@RequestHeader("Idempotency-Key") String key,@Valid @RequestBody MoneyInput input) { var req=new DrawdownRequest(id,input.amount(),key);finance.beforeDraw(customer(),id,key);return drawdowns.drawdown(req); }
    @PostMapping("/contracts/{id}/repayments") public Map<String,Object> repay(@PathVariable UUID id,@RequestHeader("Idempotency-Key") String key,@Valid @RequestBody MoneyInput input) {
        new RepaymentRequest(id,input.amount(),key);var r=finance.payment(customer(),id,"PRINCIPAL",input.amount(),key);
        r.put("operationId",r.getOrDefault("payment_id",r.get("operation_id")));r.put("principalAfter",r.get("principal_after"));r.put("availableAfter",r.get("available_after"));r.put("depositBalanceAfter",r.getOrDefault("cash_after",r.get("deposit_balance_after")));return r;
    }
    @GetMapping("/operations/{id}") public Map<String,Object> operation(@PathVariable UUID id) {
        UUID actor=customer();
        var financial=store.rows("SELECT payment_id AS operation_id,kind AS operation_kind,contract_id,journal_id,normal_paid,overdue_paid,principal_paid,principal_after,available_after,cash_after,executed_at FROM credit.finance_payment WHERE payment_id=? AND member_id=? AND status='SUCCEEDED'",id,actor);
        if(!financial.isEmpty())return financial.get(0);
        return store.one("SELECT operation_id,operation_kind,contract_id,journal_id,amount,principal_after,available_after,deposit_balance_after,executed_at "
            +"FROM credit.drawdown_operation WHERE operation_id=? AND member_id=? AND status='SUCCEEDED'",id,customer());
    }
    @GetMapping("/staff/applications") public List<Map<String,Object>> all() { return workflow.applications(staff(),true); }
    @GetMapping("/staff/applications/{id}") public Map<String,Object> staffDetail(@PathVariable UUID id) { return workflow.application(staff(),id,true); }
    @GetMapping("/staff/applications/{id}/reviews") public List<Map<String,Object>> history(@PathVariable UUID id) { staff();return workflow.history(id); }
    @PostMapping("/staff/applications/{id}/decision") public Map<String,Object> decision(@PathVariable UUID id,@Valid @RequestBody DecisionInput input) { return workflow.review(staff(),id,input.approve(),input.approvedLimit(),input.annualRate(),input.reason()); }
}
