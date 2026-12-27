package external.credit;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.ResponseEntity;
import java.util.Map;

@RestController
public class CreditAgreementSmsController {
    private final CreditAgreementSmsService service;
    public CreditAgreementSmsController(CreditAgreementSmsService service){this.service=service;}
    @PostMapping("/internal/credit-platform/agreements/sms") public Map<String,String> send(@RequestBody CreditAgreementSmsService.Request body){return service.send(body);}
    @ExceptionHandler(CreditIdentityClient.Failure.class) public ResponseEntity<Map<String,String>> failure(CreditIdentityClient.Failure e){return ResponseEntity.status(e.status).body(Map.of("code",e.code,"message","Agreement delivery unavailable"));}
}
