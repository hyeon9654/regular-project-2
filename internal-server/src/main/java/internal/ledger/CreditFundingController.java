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
 @PostMapping("/internal/ledger/credit/execute") public CreditFundingResult execute(@RequestBody CreditFundingRequest r){trace("execute",r);return service.execute(r);}
 @PostMapping("/internal/ledger/credit/lookup") public java.util.Map<String,Object> lookup(@RequestBody CreditFundingRequest r){trace("lookup",r);return service.lookup(r);}
 @GetMapping("/internal/ledger/credit/accounts/{member}/{account}/state") public java.util.Map<String,Object> state(@PathVariable long member,@PathVariable long account){return service.account(member,account);}
 @PostMapping("/internal/ledger/credit/authorizations") public java.util.Map<String,Object> authorize(@RequestBody Authorization r){trace("authorizations",r.request());return service.authorize(r.request(),r.password());}
 @PostMapping("/internal/ledger/credit/mandates") public java.util.Map<String,Object> mandate(@RequestBody CreditFundingRequest.Mandate r){return service.mandate(r);}
 @PostMapping("/internal/ledger/credit/mandates/revoke") public java.util.Map<String,String> revoke(@RequestBody CreditFundingRequest.Revocation r){return service.revoke(r);}
 // 어느 금융 요청( operation )의 어떤 시도( requestId )인지 남긴다. 요청 본문은 남기지 않는다.
 private static void trace(String action,CreditFundingRequest r){
  String operation=r==null||r.payload()==null?"":java.util.Objects.toString(r.payload().get("operationId"),"");
  LOG.info("credit_bank action={} operation={} requestId={}",action,operation.matches("[0-9a-f-]{36}")?operation:"-",org.slf4j.MDC.get("requestId"));
 }
 // 업무 거절( 비밀번호 오류 , 잔액 부족 등 )의 이유 코드를 남기고 응답은 공통 처리기와 같게 보낸다.
 @ExceptionHandler(internal.common.exception.BusinessException.class) public org.springframework.http.ResponseEntity<internal.common.exception.ErrorResponse> rejected(internal.common.exception.BusinessException error){
  LOG.info("credit_bank outcome=rejected code={} requestId={}",error.getErrorCode().name(),org.slf4j.MDC.get("requestId"));
  return internal.common.exception.ErrorResponse.of(error.getErrorCode());
 }
 @ExceptionHandler(org.springframework.dao.DataAccessException.class) public org.springframework.http.ResponseEntity<java.util.Map<String,String>> databaseFailure(org.springframework.dao.DataAccessException error){
  String code="BANK_SQL_UNCONFIRMED",state="UNKNOWN";
  for(Throwable cause=error;cause!=null;cause=cause.getCause())if(cause instanceof java.sql.SQLException sql){var match=java.util.regex.Pattern.compile("CREDIT_[A-Z_]{1,80}").matcher(java.util.Objects.toString(sql.getMessage(),""));if(match.find())code=match.group();if(sql.getSQLState()!=null&&sql.getSQLState().matches("[A-Z0-9]{5}"))state=sql.getSQLState();break;}
  LOG.warn("credit_bank outcome=unconfirmed code={} sqlstate={} requestId={}",code,state,org.slf4j.MDC.get("requestId"));
  return org.springframework.http.ResponseEntity.status(503).body(java.util.Map.of("code","CREDIT_BANK_UNCONFIRMED","message","기존 요청으로 거래 결과를 확인해 주세요"));
 }
}
