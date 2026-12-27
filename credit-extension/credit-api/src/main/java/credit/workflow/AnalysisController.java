package credit.workflow;
import java.time.LocalDate;
import java.util.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.*;

@RestController @Profile("local-demo") @RequestMapping("/api/credit")
public class AnalysisController {
 final AnalysisService a;final DemoActors actors;
 public AnalysisController(AnalysisService a,DemoActors actors){this.a=a;this.actors=actors;}
 public record Request(@NotNull LocalDate asOf){}
 public record Completion(@NotNull UUID leaseToken,Map<String,Object> result,@Pattern(regexp="[A-Z0-9_]{1,80}") String errorCode){}
 UUID customer(){return actors.require("CREDIT_CUSTOMER");}void staff(){actors.require("CREDIT_APPROVER");}
 @PostMapping("/contracts/{id}/analyses") public Map<String,Object> request(@PathVariable UUID id,@RequestHeader("Idempotency-Key") String key,@Valid @RequestBody Request r){return a.request(customer(),id,r.asOf(),key);}
 @GetMapping("/contracts/{id}/analyses") public List<Map<String,Object>> history(@PathVariable UUID id){return a.history(customer(),id);}
 @GetMapping("/contracts/{id}/analysis/latest") public Map<String,Object> latest(@PathVariable UUID id){var rows=a.history(customer(),id);var success=a.s.rows("SELECT * FROM credit.analysis_job WHERE contract_id=? AND status='SUCCEEDED' ORDER BY cutoff DESC,created_at DESC LIMIT 1",id);Map<String,Object> out=new LinkedHashMap<>();out.put("latest_request",rows.isEmpty()?null:rows.get(0));out.put("latest_success",success.isEmpty()?null:a.clean(success.get(0)));return out;}
 @GetMapping("/contracts/{id}/report") public Map<String,Object> report(@PathVariable UUID id){return latest(id);}
 @GetMapping("/analyses/{id}") public Map<String,Object> status(@PathVariable UUID id){return a.job(customer(),id);}
 @PostMapping("/analyses/{id}/retry") public Map<String,Object> retry(@PathVariable UUID id){var actor=customer();a.job(actor,id);if("direct-local".equals(a.transport))a.process(id);else if("redis".equals(a.transport))a.publish(id);return a.job(actor,id);}
 @PostMapping("/staff/contracts/{id}/analyses") public Map<String,Object> staffRequest(@PathVariable UUID id,@RequestHeader("Idempotency-Key") String key,@Valid @RequestBody Request r){staff();return a.request(a.owner(id),id,r.asOf(),key);}
 @GetMapping("/staff/contracts/{id}/analyses") public List<Map<String,Object>> staffHistory(@PathVariable UUID id){staff();return a.history(a.owner(id),id);}
 @GetMapping("/staff/analyses") public List<Map<String,Object>> byBand(@RequestParam(required=false) String band){staff();return (band==null?a.s.rows("SELECT * FROM credit.analysis_job ORDER BY created_at DESC LIMIT 200"):a.s.rows("SELECT j.* FROM (SELECT DISTINCT ON(contract_id) * FROM credit.analysis_job WHERE status='SUCCEEDED' ORDER BY contract_id,cutoff DESC,created_at DESC) j JOIN credit.loan_contract c USING(contract_id) WHERE c.status='ACTIVE' AND j.band=? ORDER BY j.created_at DESC LIMIT 200",band)).stream().map(a::clean).toList();}
 @GetMapping("/staff/analysis/model") public Map<String,Object> model(){staff();return a.remote("/v1/model",null);}
 @PostMapping("/analysis-worker/jobs/{id}/claim") public Map<String,Object> claim(@PathVariable UUID id){return a.claim(id);}
 @PostMapping("/analysis-worker/jobs/{id}/complete") public Map<String,String> complete(@PathVariable UUID id,@Valid @RequestBody Completion r){a.finish(id,r.leaseToken(),r.result(),r.errorCode());return Map.of("status","STORED");}
}
