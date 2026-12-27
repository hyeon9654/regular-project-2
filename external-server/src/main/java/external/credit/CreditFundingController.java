package external.credit;
import java.util.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.core.Authentication;
import org.springframework.http.ResponseEntity;

@RestController
public class CreditFundingController {
 public record Authorization(Map<String,Object> request,String password){
  @Override public String toString(){return "Authorization[request=REDACTED,password=REDACTED]";}
 }
 public record Mandate(java.util.UUID mandateId,java.math.BigDecimal ceiling,String password){@Override public String toString(){return "Mandate[redacted]";}}
 public record BorrowConsent(boolean agree){}
 private final CreditFundingService funding;
 public CreditFundingController(CreditFundingService funding){this.funding=funding;}
 @PostMapping("/api/customer/credit/contracts/{id}/funding-authorizations") public Map<String,Object> authorize(Authentication a,@PathVariable UUID id,@RequestBody Authorization body){return funding.authorize(a,id,body.request(),body.password());}
 @GetMapping("/api/customer/credit/funding/{id}") public Object result(Authentication a,@PathVariable UUID id){return funding.result(a,id);}
 @PostMapping("/api/customer/credit/contracts/{id}/mandates") public Map<String,Object> mandate(Authentication a,@PathVariable UUID id,@RequestBody Mandate body){return funding.mandate(a,id,body.mandateId(),body.ceiling(),body.password());}
 @PostMapping("/api/customer/credit/contracts/{id}/mandates/{mid}/revoke") public Map<String,Object> revoke(Authentication a,@PathVariable UUID id,@PathVariable UUID mid){return funding.revoke(a,id,mid);}
 @PostMapping("/api/customer/credit/contracts/{id}/interest-credit-consent") public Object consent(Authentication a,@PathVariable UUID id,@RequestBody BorrowConsent body){return funding.borrowConsent(a,id,body.agree());}
 @GetMapping("/api/customer/credit/contracts/{id}/extensions") public Object extensions(Authentication a,@PathVariable UUID id){return funding.customerRoute(a,CreditIdentityClient.Operation.EXTENSIONS,id,null);}
 @PostMapping("/api/customer/credit/contracts/{id}/extensions") public Object extensionRequest(Authentication a,@PathVariable UUID id){return funding.customerRoute(a,CreditIdentityClient.Operation.REQUEST_EXTENSION,id,null);}
 @GetMapping("/api/customer/credit/extensions/{id}") public Object extension(Authentication a,@PathVariable UUID id){return funding.customerRoute(a,CreditIdentityClient.Operation.EXTENSION,id,null);}
 @PostMapping("/api/customer/credit/extensions/{id}/{action}") public Object extensionAction(Authentication a,@PathVariable UUID id,@PathVariable String action,@RequestBody Map<String,Object> body){var op=switch(action){case "consents"->CreditIdentityClient.Operation.EXTENSION_CONSENT;case "apply"->CreditIdentityClient.Operation.EXTENSION_APPLY;default->throw new CreditIdentityClient.Failure(404,"NOT_FOUND");};return funding.customerRoute(a,op,id,body);}
 @PostMapping("/api/customer/credit/extensions/{id}/otp/{action}") public Object extensionOtp(Authentication a,@PathVariable UUID id,@PathVariable String action,@RequestBody(required=false) Map<String,Object> body){var op=switch(action){case "challenges"->CreditIdentityClient.Operation.EXTENSION_ISSUE;case "verify"->CreditIdentityClient.Operation.EXTENSION_VERIFY;default->throw new CreditIdentityClient.Failure(404,"NOT_FOUND");};return funding.customerRoute(a,op,id,body);}
 @PostMapping("/api/customer/credit/contracts/{id}/closure") public Object closure(Authentication a,@PathVariable UUID id){return funding.customerRoute(a,CreditIdentityClient.Operation.CLOSURE,id,null);}
 @PostMapping("/api/staff/credit/extensions/{id}/decision") public Object extensionDecision(Authentication a,@PathVariable UUID id,@RequestBody Map<String,Object> body){return funding.staffExtension(a,id,body);}
 @PostMapping("/api/staff/credit/funding/{id}/recover") public Object recover(Authentication a,@PathVariable UUID id,@RequestBody Map<String,Object> body){return funding.staffRecovery(a,id,body);}
 @PostMapping("/internal/credit-platform/funding/execute") public Map<String,Object> execute(@RequestBody Map<String,Object> body){return funding.execute(body);}
 @PostMapping("/internal/credit-platform/funding/lookup") public Map<String,Object> lookup(@RequestBody Map<String,Object> body){return funding.lookup(body);}
 @ExceptionHandler(CreditIdentityClient.Failure.class) public ResponseEntity<Map<String,String>> failure(CreditIdentityClient.Failure e){return ResponseEntity.status(e.status).body(Map.of("code",e.code,"message","Funding result unavailable; retain the original request"));}
}
