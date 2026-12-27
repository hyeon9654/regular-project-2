package internal.ledger;
import internal.ledger.dto.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

@RestController @ConditionalOnProperty(name="fink.ledger.credit.enabled",havingValue="true")
public class CreditFundingController {
 private static final org.slf4j.Logger LOG=org.slf4j.LoggerFactory.getLogger(CreditFundingController.class);
 public record Authorization(CreditFundingRequest request,String password){@Override public String toString(){return "Authorization[redacted]";}}
 private final CreditFundingService service;
 public CreditFundingController(CreditFundingService service){this.service=service;}
 @PostMapping("/internal/ledger/credit/execute") public CreditFundingResult execute(@RequestBody CreditFundingRequest r){return service.execute(r);}
 @PostMapping("/internal/ledger/credit/lookup") public java.util.Map<String,Object> lookup(@RequestBody CreditFundingRequest r){return service.lookup(r);}
 @GetMapping("/internal/ledger/credit/accounts/{member}/{account}/state") public java.util.Map<String,Object> state(@PathVariable long member,@PathVariable long account){return service.account(member,account);}
 @PostMapping("/internal/ledger/credit/authorizations") public java.util.Map<String,Object> authorize(@RequestBody Authorization r){return service.authorize(r.request(),r.password());}
 @PostMapping("/internal/ledger/credit/mandates") public java.util.Map<String,Object> mandate(@RequestBody CreditFundingRequest.Mandate r){return service.mandate(r);}
 @PostMapping("/internal/ledger/credit/mandates/revoke") public java.util.Map<String,String> revoke(@RequestBody CreditFundingRequest.Revocation r){return service.revoke(r);}
 @ExceptionHandler(org.springframework.dao.DataAccessException.class) public org.springframework.http.ResponseEntity<java.util.Map<String,String>> databaseFailure(org.springframework.dao.DataAccessException error){
  String code="BANK_SQL_UNCONFIRMED",state="UNKNOWN";
  for(Throwable cause=error;cause!=null;cause=cause.getCause())if(cause instanceof java.sql.SQLException sql){var match=java.util.regex.Pattern.compile("CREDIT_[A-Z_]{1,80}").matcher(java.util.Objects.toString(sql.getMessage(),""));if(match.find())code=match.group();if(sql.getSQLState()!=null&&sql.getSQLState().matches("[A-Z0-9]{5}"))state=sql.getSQLState();break;}
  LOG.warn("credit_bank outcome=unconfirmed code={} sqlstate={}",code,state);
  return org.springframework.http.ResponseEntity.status(503).body(java.util.Map.of("code","CREDIT_BANK_UNCONFIRMED","message","Use the original request to confirm the result"));
 }
}
