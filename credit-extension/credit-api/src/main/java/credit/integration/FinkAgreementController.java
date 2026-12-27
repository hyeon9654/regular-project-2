package credit.integration;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.*;
import credit.workflow.WorkflowFailure;
import org.springframework.dao.DataAccessException;
import org.springframework.http.ResponseEntity;

@RestController @Profile("fink-bridge") @RequestMapping("/internal/fink/credit/customer/applications/{id}")
public final class FinkAgreementController {
    public record Consent(UUID conditionsVersion,String termsVersion,boolean agree){}
    public record Verification(UUID challengeId,String code){}
    private final FinkAgreementService service;
    public FinkAgreementController(FinkAgreementService service){this.service=service;}
    @GetMapping("/terms") public Map<String,Object> terms(@PathVariable UUID id){return service.terms(id);}
    @PostMapping("/consents") public Map<String,String> consent(@PathVariable UUID id,@RequestBody Consent body){service.consent(id,body.conditionsVersion(),body.termsVersion(),body.agree());return Map.of("status","AGREED");}
    @PostMapping("/otp/challenges") public Map<String,Object> issue(@PathVariable UUID id){return service.issue(id);}
    @PostMapping("/otp/verify") public Map<String,String> verify(@PathVariable UUID id,@RequestBody Verification body){String status=service.verify(id,body.challengeId(),body.code());if(!"VERIFIED".equals(status))throw new WorkflowFailure(status,status.equals("FORBIDDEN")?403:422);return Map.of("status",status);}
    @ExceptionHandler(DataAccessException.class) public ResponseEntity<Map<String,String>> databaseFailure(DataAccessException error){
        String code=error instanceof org.springframework.dao.EmptyResultDataAccessException?"OTP_REQUIRED":"OTP_UNAVAILABLE";int status=code.equals("OTP_REQUIRED")?422:503;
        for(Throwable cause=error;cause!=null;cause=cause.getCause())if(cause instanceof java.sql.SQLException sql){
            String first=Objects.toString(sql.getMessage(),"").split("[\\r\\n]",2)[0].replace("ERROR: ","");
            if(Set.of("CREDIT_FORBIDDEN","CREDIT_TERMS_CHANGED","CREDIT_OTP_RESEND_LIMIT","CREDIT_INVALID_INPUT").contains(first)){code=first.substring(7);status=code.equals("FORBIDDEN")?403:code.equals("INVALID_INPUT")?400:422;break;}
        }
        return ResponseEntity.status(status).body(Map.of("code",code,"message","약정 조건과 인증 상태를 확인해 주세요."));
    }
}
