package credit.integration;
import java.util.*;
import java.math.BigDecimal;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.ResponseEntity;
import org.springframework.dao.DataAccessException;

@RestController @Profile("fink-bridge") @RequestMapping("/internal/fink/credit/customer")
public final class FinkFundingController {
    public record Money(BigDecimal amount,String requestKey){}
    public record Payment(BigDecimal amount,String requestKey,String mode,String kind){}
    public record Activation(UUID challengeId,UUID conditionsVersion){}
    public record Mandate(UUID mandateId,BigDecimal ceiling){}
    public record BorrowConsent(boolean agree){}
    private final FinkLiveFinanceService service;
    public FinkFundingController(FinkLiveFinanceService service){this.service=service;}
    @PostMapping("/contracts/{id}/activate") public Map<String,Object> activate(@PathVariable UUID id,@RequestBody Activation body){return service.activate(id,body.challengeId(),body.conditionsVersion());}
    @PostMapping("/contracts/{id}/drawdowns") public Map<String,Object> draw(@PathVariable UUID id,@RequestBody Money body){return service.prepare(id,"DRAW",body.amount(),body.requestKey());}
    @PostMapping("/contracts/{id}/payments") public Map<String,Object> pay(@PathVariable UUID id,@RequestBody Payment body){
        if(body.mode()!=null&&!body.mode().equals("GENERAL")||body.kind()!=null&&!body.kind().equals("GENERAL"))throw new credit.workflow.WorkflowFailure("GENERAL_REPAYMENT_CONSENT_REQUIRED",422);
        return service.prepare(id,"GENERAL_REPAY",body.amount(),body.requestKey());
    }
    @GetMapping("/funding/{id}") public Map<String,Object> result(@PathVariable UUID id){return service.result(id);}
    @PostMapping("/funding/{id}/authorized") public Map<String,String> authorized(@PathVariable UUID id){service.authorized(id);return Map.of("status","AUTHORIZED");}
    @PostMapping("/contracts/{id}/mandates") public Map<String,Object> mandate(@PathVariable UUID id,@RequestBody Mandate body){return service.mandate(id,body.mandateId(),body.ceiling());}
    @PostMapping("/contracts/{id}/mandates/registered") public Map<String,String> registered(@PathVariable UUID id,@RequestBody Mandate body){service.mandateRegistered(id,body.mandateId());return Map.of("status","REGISTERED");}
    @PostMapping("/contracts/{id}/mandates/revoke") public Map<String,Object> revoke(@PathVariable UUID id,@RequestBody Mandate body){return service.revoke(id,body.mandateId());}
    @PostMapping("/contracts/{id}/interest-credit-consent") public Map<String,String> borrow(@PathVariable UUID id,@RequestBody BorrowConsent body){service.borrowConsent(id,body.agree());return Map.of("status","RECORDED");}
    @ExceptionHandler(DataAccessException.class) public ResponseEntity<Map<String,String>> databaseFailure(DataAccessException e){
        String raw=FinkLiveFinanceService.sqlCode(e);String code="FUNDING_UNCONFIRMED";int status=503;
        if(Set.of("CREDIT_FORBIDDEN","CREDIT_OTP_REQUIRED","CREDIT_OTP_EXPIRED","CREDIT_OTP_RESEND_LIMIT","CREDIT_TERMS_CHANGED","CREDIT_CONTRACT_NOT_ACTIVE","CREDIT_IDEMPOTENCY_CONFLICT","CREDIT_INVALID_INPUT","CREDIT_EXCEEDS_DEBT","CREDIT_FUNDING_CAPACITY_EXCEEDED","CREDIT_PAYMENT_PENDING","CREDIT_ELIGIBILITY_EXPIRED","CREDIT_PLATFORM_RESTRICTED","CREDIT_MANDATE_REQUIRED","CREDIT_DRAWDOWN_RESTRICTED","CREDIT_EXTENSION_NOT_ELIGIBLE","CREDIT_EXTENSION_STATE_CONFLICT","CREDIT_DELINQUENT","CREDIT_CLOSURE_OBLIGATIONS").contains(raw)){
            code=raw.substring(7);status=raw.equals("CREDIT_FORBIDDEN")?403:raw.equals("CREDIT_INVALID_INPUT")?400:raw.equals("CREDIT_IDEMPOTENCY_CONFLICT")||raw.equals("CREDIT_PAYMENT_PENDING")?409:422;
        }return ResponseEntity.status(status).body(Map.of("code",code,"message","금융 요청 상태와 원래 요청 번호를 확인해 주세요."));
    }
}
