package credit.integration;
import java.util.*;
import java.math.BigDecimal;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.*;
import credit.workflow.WorkflowFailure;

@RestController @Profile("fink-bridge") @RequestMapping("/internal/fink/credit")
public final class FinkLifecycleController {
    public record Consent(UUID conditionsVersion,boolean agree){}
    public record Verification(UUID challengeId,String code){@Override public String toString(){return "ExtensionVerification[redacted]";}}
    public record Apply(UUID conditionsVersion,UUID challengeId){}
    public record Decision(boolean approve,BigDecimal annualRate,String reason){}
    public record Recovery(String reason){}
    private final FinkLiveFinanceService f;
    public FinkLifecycleController(FinkLiveFinanceService f){this.f=f;}
    @GetMapping("/customer/contracts/{id}/extensions") public List<Map<String,Object>> extensions(@PathVariable UUID id){return f.extensions(id);}
    @PostMapping("/customer/contracts/{id}/extensions") public Map<String,Object> request(@PathVariable UUID id){return f.requestExtension(id);}
    @GetMapping("/customer/extensions/{id}") public Map<String,Object> extension(@PathVariable UUID id){return f.extension(id);}
    @PostMapping("/customer/extensions/{id}/consents") public Map<String,String> consent(@PathVariable UUID id,@RequestBody Consent body){if(!body.agree())throw new WorkflowFailure("CONSENT_REQUIRED",400);f.consentExtension(id,body.conditionsVersion());return Map.of("status","AGREED");}
    @PostMapping("/customer/extensions/{id}/otp/challenges") public Map<String,Object> issue(@PathVariable UUID id){return f.extensionOtp(id);}
    @PostMapping("/customer/extensions/{id}/otp/verify") public Map<String,String> verify(@PathVariable UUID id,@RequestBody Verification body){var state=f.verifyExtension(id,body.challengeId(),body.code());if(!state.equals("VERIFIED"))throw new WorkflowFailure(state,state.equals("FORBIDDEN")?403:422);return Map.of("status",state);}
    @PostMapping("/customer/extensions/{id}/apply") public Map<String,Object> apply(@PathVariable UUID id,@RequestBody Apply body){return f.applyExtension(id,body.conditionsVersion(),body.challengeId());}
    @PostMapping("/customer/contracts/{id}/closure") public Map<String,Object> close(@PathVariable UUID id){return f.close(id);}
    @PostMapping("/staff/extensions/{id}/decision") public Map<String,Object> decide(@PathVariable UUID id,@RequestBody Decision body){return f.decideExtension(id,body.approve(),body.annualRate(),body.reason());}
    @PostMapping("/staff/funding/{id}/recover") public Map<String,Object> recover(@PathVariable UUID id,@RequestBody Recovery body){return f.recover(id,body.reason());}
    @ExceptionHandler(org.springframework.dao.DataAccessException.class) public org.springframework.http.ResponseEntity<Map<String,String>> failure(org.springframework.dao.DataAccessException e){return new FinkFundingController(f).databaseFailure(e);}
}
