package credit.integration;
import credit.identity.FinkIdentityAccess;
import credit.workflow.*;
import java.util.*;
import java.time.*;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.core.env.Environment;
import tools.jackson.databind.json.JsonMapper;

/** Existing model boundary with genuine FINK ownership. No Basic/demo principal or financial write. */
@RestController @Profile("fink-bridge") @RequestMapping("/internal/fink/credit/customer")
public class FinkAnalysisController {
 public record Request(LocalDate asOf,String requestKey){}
 private final FinkIdentityAccess actors;private final AnalysisService analysis;private final boolean direct;
 public FinkAnalysisController(FinkIdentityAccess actors,JdbcTemplate jdbc,DataSourceTransactionManager manager,Clock clock,Environment env){
  this.actors=actors;direct="direct-local".equals(env.getProperty("CREDIT_ANALYSIS_TRANSPORT","disabled"));var store=new WorkflowStore(jdbc);
  analysis=new AnalysisService(store,new WorkflowService(store,new TransactionTemplate(manager),new java.math.BigDecimal("500000"),java.math.BigDecimal.ZERO),JsonMapper.builder().build(),clock,env);
 }
 @PostMapping("/contracts/{id}/analyses") public Map<String,Object> request(@PathVariable UUID id,@RequestBody Request body){
  if(body.asOf()==null||body.requestKey()==null||!body.requestKey().matches("[A-Za-z0-9._:-]{1,128}"))throw new WorkflowFailure("INVALID_INPUT",400);
  var actor=actors.customer();if(!direct)throw new WorkflowFailure("ANALYSIS_NOT_CONFIGURED",503);
  return analysis.request(actor,id,body.asOf(),body.requestKey());
 }
 @GetMapping("/analyses/{id}") public Map<String,Object> result(@PathVariable UUID id){return analysis.job(actors.customer(),id);}
 @ExceptionHandler(org.springframework.dao.DataAccessException.class) public org.springframework.http.ResponseEntity<Map<String,String>> databaseFailure(){return org.springframework.http.ResponseEntity.status(503).body(Map.of("code","ANALYSIS_SCHEMA_OR_SOURCE_UNAVAILABLE","message","Analysis is unavailable; financial processing is independent."));}
}
