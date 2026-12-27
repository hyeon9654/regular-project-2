package credit.workflow;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.sql.Date;
import java.time.LocalDate;
import java.util.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.context.annotation.Profile;

@RestController @Profile("local-demo") @RequestMapping("/api/credit")
public class FinanceController {
    final FinanceService f;final DemoActors actors;
    public FinanceController(FinanceService f,DemoActors actors){this.f=f;this.actors=actors;}
    UUID customer(){return actors.require("CREDIT_CUSTOMER");}UUID staff(){return actors.require("CREDIT_APPROVER");}
    public record Consent(@AssertTrue boolean agree,@NotBlank String policyVersion,@NotNull Boolean enabled){}
    public record Payment(@NotNull @DecimalMin("1") @Digits(integer=12,fraction=0) BigDecimal amount,@NotBlank @Pattern(regexp="GENERAL|PRINCIPAL") String mode){}
    public record Rate(@NotNull LocalDate effectiveDate,@NotNull BigDecimal baseRate,@NotNull BigDecimal spreadRate,@NotNull BigDecimal preferenceRate,@NotBlank String reason){}
    public record Review(@NotNull LocalDate revisedDue,@NotBlank String reason){}
    public record Decision(@NotNull Boolean approve,BigDecimal annualRate,@NotBlank String reason){}
    public record ExtensionConsent(@AssertTrue boolean agree,@NotNull UUID conditionsVersion){}
    public record Otp(@NotNull UUID challengeId,@NotNull @Size(max=32) String code){}
    public record Apply(@NotNull UUID conditionsVersion,@NotNull UUID challengeId){}
    public record Retry(@NotNull LocalDate businessDate,@NotBlank String jobType){}
    @GetMapping("/contracts/{id}/finance") public Map<String,Object> status(@PathVariable UUID id){return f.status(customer(),id);}
    @GetMapping("/contracts/{id}/rates") public List<Map<String,Object>> rates(@PathVariable UUID id){f.owned(customer(),id);return f.s.rows("SELECT * FROM credit.contract_rate_history WHERE contract_id=? ORDER BY effective_date",id);}
    @GetMapping("/contracts/{id}/invoices") public List<Map<String,Object>> invoices(@PathVariable UUID id){var a=customer();f.prepare(a,id);return f.s.rows("SELECT * FROM credit.invoice_balance WHERE contract_id=? ORDER BY due_date",id);}
    @GetMapping("/contracts/{id}/payments") public List<Map<String,Object>> payments(@PathVariable UUID id){f.owned(customer(),id);return f.s.rows("SELECT * FROM credit.finance_payment WHERE contract_id=? ORDER BY executed_at",id);}
    @GetMapping("/contracts/{id}/daily-interest") public List<Map<String,Object>> daily(@PathVariable UUID id){var a=customer();f.prepare(a,id);return f.s.rows("SELECT * FROM credit.finance_daily_features WHERE contract_id=? ORDER BY business_date DESC LIMIT 400",id);}
    @GetMapping("/contracts/{id}/features") public List<Map<String,Object>> features(@PathVariable UUID id){return daily(id);}
    @GetMapping("/contracts/{id}/transactions") public List<Map<String,Object>> transactions(@PathVariable UUID id){f.owned(customer(),id);return f.s.rows("SELECT j.journal_id,j.operation_id,j.event_type,j.business_date,j.occurred_at,l.debit AS cash_out,l.credit AS cash_in FROM credit.contract_payout p JOIN credit.journal_line l ON l.ledger_account_id=p.deposit_ledger_account_id JOIN credit.journal j USING(journal_id) WHERE p.contract_id=? AND j.status='POSTED' ORDER BY j.occurred_at DESC LIMIT 400",id);}
    @GetMapping("/contracts/{id}/interest-estimate") public Map<String,Object> estimate(@PathVariable UUID id){var c=f.owned(customer(),id);var r=f.s.one("SELECT annual_rate FROM credit.contract_rate_history WHERE contract_id=? AND effective_date<=? ORDER BY effective_date DESC LIMIT 1",id,Date.valueOf(LocalDate.now(f.clock)));BigDecimal rate=(BigDecimal)r.get("annual_rate");if(LocalDate.now(f.clock).isAfter(LocalDate.parse(c.get("effective_maturity").toString())))rate=rate.add(new BigDecimal(".03")).min(new BigDecimal(".15"));return Map.of("kind","CURRENT_PRINCIPAL_ESTIMATE","amount",credit.interest.InterestCalculation.daily((BigDecimal)c.get("used_principal"),rate,LocalDate.now(f.clock)),"finalized",false);}
    @PostMapping("/contracts/{id}/interest-credit-consent") public Map<String,Object> consent(@PathVariable UUID id,@Valid @RequestBody Consent c){var a=customer();return f.w.transaction(()->f.s.one("SELECT credit.finance_consent(?::uuid,?::uuid,?,?) AS consent_id",a,id,c.enabled(),c.policyVersion()));}
    @PostMapping("/contracts/{id}/payments") public Map<String,Object> pay(@PathVariable UUID id,@RequestHeader("Idempotency-Key") String key,@Valid @RequestBody Payment p){if(!Set.of("GENERAL","PRINCIPAL").contains(p.mode()))throw new WorkflowFailure("INVALID_INPUT",400);return f.payment(customer(),id,p.mode(),p.amount(),key);}
    @PostMapping("/contracts/{id}/payment-preview") public Map<String,Object> preview(@PathVariable UUID id,@Valid @RequestBody Payment p){var c=f.status(customer(),id);var debt=(Map<?,?>)c.get("debts");BigDecimal overdue=(BigDecimal)debt.get("overdue_unpaid"),normal=(BigDecimal)debt.get("normal_unpaid"),principal=(BigDecimal)c.get("used_principal");if(p.amount().compareTo(overdue.add(normal).add(principal))>0)throw new WorkflowFailure("EXCEEDS_TOTAL_DEBT",422);if("PRINCIPAL".equals(p.mode())&&overdue.add(normal).signum()>0)throw new WorkflowFailure("PRIORITY_DEBT_PRESENT",422);BigDecimal o=p.amount().min(overdue),n=p.amount().subtract(o).min(normal);return Map.of("overdue_paid",o,"normal_paid",n,"principal_paid",p.amount().subtract(o).subtract(n),"binding",false);}
    @PostMapping("/contracts/{id}/extensions") public Map<String,Object> extend(@PathVariable UUID id){var a=customer();f.prepare(a,id);return f.w.transaction(()->f.s.one("SELECT * FROM credit.request_extension(?::uuid,?::uuid)",a,id));}
    @GetMapping("/contracts/{id}/extensions") public List<Map<String,Object>> extensions(@PathVariable UUID id){f.owned(customer(),id);return f.s.rows("SELECT * FROM credit.contract_extension WHERE contract_id=? ORDER BY created_at",id);}
    @PostMapping("/extensions/{id}/consent") public Map<String,String> extConsent(@PathVariable UUID id,@Valid @RequestBody ExtensionConsent c){var a=customer();f.w.transaction(()->f.s.one("SELECT credit.consent_extension(?::uuid,?::uuid,?::uuid) AS result",a,id,c.conditionsVersion()));return Map.of("status","AGREED");}
    @PostMapping("/extensions/{id}/otp") public Map<String,Object> extOtp(@PathVariable UUID id){return f.extensionOtp(customer(),id);}
    @PostMapping("/extensions/{id}/otp/verify") public Map<String,String> extVerify(@PathVariable UUID id,@Valid @RequestBody Otp p){return f.verifyExtension(customer(),id,p.challengeId(),p.code());}
    @PostMapping("/extensions/{id}/activate") public Map<String,Object> extActivate(@PathVariable UUID id,@Valid @RequestBody Apply p){var a=customer();var e=f.extension(a,id);f.prepare(a,UUID.fromString(e.get("contract_id").toString()));return f.w.transaction(()->f.s.one("SELECT * FROM credit.apply_extension(?::uuid,?::uuid,?::uuid,?::uuid)",a,id,p.conditionsVersion(),p.challengeId()));}
    @PostMapping("/contracts/{id}/closure") public Map<String,Object> close(@PathVariable UUID id){var a=customer();f.prepare(a,id);f.w.transaction(()->f.s.one("SELECT credit.request_closure(?::uuid,?::uuid) AS result",a,id));return f.s.one("SELECT * FROM credit.contract_closure WHERE contract_id=?",id);}
    @GetMapping("/contracts/{id}/closure") public List<Map<String,Object>> closure(@PathVariable UUID id){f.owned(customer(),id);return f.s.rows("SELECT * FROM credit.contract_closure WHERE contract_id=?",id);}
    @GetMapping("/staff/contracts") public List<Map<String,Object>> contracts(){staff();return f.s.rows("SELECT c.*,credit.effective_maturity(c.contract_id) AS effective_maturity FROM credit.loan_contract c ORDER BY created_at DESC LIMIT 200");}
    @GetMapping("/staff/contracts/{id}/invoices") public List<Map<String,Object>> staffInvoices(@PathVariable UUID id){staff();return f.s.rows("SELECT * FROM credit.invoice_balance WHERE contract_id=? ORDER BY due_date",id);}
    @GetMapping("/staff/contracts/{id}/payments") public List<Map<String,Object>> staffPayments(@PathVariable UUID id){staff();return f.s.rows("SELECT * FROM credit.finance_payment WHERE contract_id=? ORDER BY executed_at",id);}
    @GetMapping("/staff/contracts/{id}/rates") public List<Map<String,Object>> staffRates(@PathVariable UUID id){staff();return f.s.rows("SELECT * FROM credit.contract_rate_history WHERE contract_id=? ORDER BY effective_date",id);}
    @GetMapping("/staff/contracts/{id}/finance") public Map<String,Object> staffStatus(@PathVariable UUID id){staff();var c=f.s.one("SELECT member_id FROM credit.loan_contract WHERE contract_id=?",id);return f.status(UUID.fromString(c.get("member_id").toString()),id);}
    @GetMapping("/staff/extensions") public List<Map<String,Object>> staffExtensions(){staff();return f.s.rows("SELECT * FROM credit.contract_extension ORDER BY created_at DESC LIMIT 200");}
    @PostMapping("/staff/extensions/{id}/decision") public Map<String,Object> decide(@PathVariable UUID id,@Valid @RequestBody Decision d){var a=staff();return f.w.transaction(()->f.s.one("SELECT * FROM credit.decide_extension(?::uuid,?::uuid,?,?::numeric,?)",a,id,d.approve(),d.annualRate(),d.reason()));}
    @PostMapping("/staff/contracts/{id}/rates") public Map<String,String> rate(@PathVariable UUID id,@Valid @RequestBody Rate r){var a=staff();f.w.transaction(()->f.s.one("SELECT credit.schedule_contract_rate(?::uuid,?::uuid,?::date,?::numeric,?::numeric,?::numeric,?) AS result",a,id,Date.valueOf(r.effectiveDate()),r.baseRate(),r.spreadRate(),r.preferenceRate(),r.reason()));return Map.of("status","SCHEDULED");}
    @PostMapping("/staff/invoices/{id}/review") public Map<String,String> review(@PathVariable UUID id,@Valid @RequestBody Review r){var a=staff();f.w.transaction(()->f.s.one("SELECT credit.review_late_invoice(?::uuid,?::uuid,?::date,?) AS result",a,id,Date.valueOf(r.revisedDue()),r.reason()));return Map.of("status","REVIEWED");}
    @GetMapping("/staff/finance/jobs") public List<Map<String,Object>> jobs(){staff();return f.s.rows("SELECT * FROM credit.finance_job ORDER BY started_at DESC LIMIT 200");}
    @PostMapping("/staff/finance/jobs/run") public Map<String,String> runJobs(){staff();new FinanceJobs(f).tick();return Map.of("status","TRIGGERED");}
    @PostMapping("/staff/contracts/{id}/jobs/requeue") public Map<String,String> requeue(@PathVariable UUID id,@Valid @RequestBody Retry r){var a=staff();f.w.transaction(()->f.s.one("SELECT credit.requeue_finance_job(?::uuid,?::uuid,?::date,?) AS result",a,id,Date.valueOf(r.businessDate()),r.jobType()));return Map.of("status","REQUEUED");}
    @GetMapping("/staff/finance/notifications") public List<Map<String,Object>> notices(){staff();return f.s.rows("SELECT * FROM credit.finance_notification ORDER BY created_at DESC LIMIT 200");}
    @PostMapping("/staff/contracts/{id}/auto-payment") public Map<String,Object> auto(@PathVariable UUID id){staff();var c=f.s.one("SELECT member_id FROM credit.loan_contract WHERE contract_id=?",id);return f.payment(UUID.fromString(c.get("member_id").toString()),id,"AUTO",BigDecimal.ZERO,"auto:"+LocalDate.now(f.clock));}
}
