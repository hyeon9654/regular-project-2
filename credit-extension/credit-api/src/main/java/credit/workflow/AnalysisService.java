package credit.workflow;

import java.net.URI;
import java.net.http.*;
import java.time.*;
import java.sql.Date;
import java.util.*;
import org.springframework.core.env.Environment;
import tools.jackson.databind.json.JsonMapper;

/** Analysis-only transactions. No finance service or write method is called here. */
public final class AnalysisService {
    final WorkflowStore s;final WorkflowService w;final JsonMapper json;final Clock clock;final String token,transport;
    final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).followRedirects(HttpClient.Redirect.NEVER).build();
    public AnalysisService(WorkflowStore s,WorkflowService w,JsonMapper json,Clock clock,Environment env){
        this.s=s;this.w=w;this.json=json;this.clock=clock;token=env.getProperty("CREDIT_AI_SERVICE_TOKEN","");transport=env.getProperty("CREDIT_ANALYSIS_TRANSPORT","disabled");
        if(!Set.of("disabled","direct-local","redis").contains(transport))throw new IllegalArgumentException("Invalid isolated analysis transport");
    }
    UUID owner(UUID cid){return UUID.fromString(s.one("SELECT member_id FROM credit.loan_contract WHERE contract_id=?",cid).get("member_id").toString());}
    void check(UUID actor,UUID cid){if(!owner(cid).equals(actor))throw new WorkflowFailure("FORBIDDEN",403);}
    Map<String,Object> clean(Map<String,Object> row){
        var result=new LinkedHashMap<>(row);result.remove("snapshot");result.remove("lease_token");
        if(result.get("result") instanceof String raw)try{result.put("result",json.readValue(raw,Map.class));}catch(Exception e){throw new WorkflowFailure("ANALYSIS_RESULT_INVALID",503);}
        return result;
    }
    public Map<String,Object> request(UUID actor,UUID cid,LocalDate day,String key){
        check(actor,cid);
        var row=w.transaction(()->s.one("SELECT * FROM credit.create_analysis(?::uuid,?::uuid,?::date,?)",actor,cid,Date.valueOf(day),key));
        UUID id=UUID.fromString(row.get("job_id").toString());
        if("direct-local".equals(transport))process(id);
        else if("redis".equals(transport))publish(id);
        return job(actor,id);
    }
    public Map<String,Object> job(UUID actor,UUID id){var r=s.one("SELECT * FROM credit.analysis_job WHERE job_id=?",id);if(!actor.toString().equals(r.get("member_id")))throw new WorkflowFailure("FORBIDDEN",403);return clean(r);}
    public List<Map<String,Object>> history(UUID actor,UUID cid){check(actor,cid);return s.rows("SELECT * FROM credit.analysis_job WHERE contract_id=? ORDER BY created_at DESC LIMIT 100",cid).stream().map(this::clean).toList();}
    public Map<String,Object> claim(UUID id){
        UUID lease=UUID.randomUUID();boolean ok=w.transaction(()->Boolean.TRUE.equals(s.jdbc.queryForObject("SELECT credit.claim_analysis(?::uuid,?::uuid)",Boolean.class,id,lease)));
        var r=s.one("SELECT * FROM credit.analysis_job WHERE job_id=?",id);
        if(!ok)return Map.of("claimed",false,"status",r.get("status"),"attempts",r.get("attempts"));
        try{
            Map<String,Object> payload=json.readValue(r.get("snapshot").toString(),Map.class);
            // Training cash features exclude known loan/debt movements. Preserve gross flows for the report.
            for(Object item:(List<?>)payload.get("records")) {
                Map<String,Object> day=(Map<String,Object>)item;
                if(day.containsKey("cash_in")&&day.get("cash_in")==null || day.containsKey("cash_out")&&day.get("cash_out")==null){
                    day.put("gross_cash_in",day.get("cash_in"));day.put("gross_cash_out",day.get("cash_out"));continue;
                }
                var in=money(day,"cash_in");var out=money(day,"cash_out");
                day.put("gross_cash_in",in);day.put("gross_cash_out",out);
                day.put("cash_in",in.subtract(money(day,"draw")).max(java.math.BigDecimal.ZERO));
                day.put("cash_out",out.subtract(money(day,"repay")).subtract(money(day,"interest_paid")).max(java.math.BigDecimal.ZERO));
            }
            return Map.of("claimed",true,"lease_token",lease.toString(),"snapshot",payload);
        }
        catch(Exception e){finish(id,lease,null,"SNAPSHOT_INVALID");throw new WorkflowFailure("SNAPSHOT_INVALID",503);}
    }
    static java.math.BigDecimal money(Map<String,Object> row,String key){return new java.math.BigDecimal(Objects.toString(row.get(key),"0"));}
    public void finish(UUID id,UUID lease,Map<String,Object> answer,String error){
        try {String body=answer==null?null:json.writeValueAsString(answer);
            w.transaction(()->s.one("SELECT credit.finish_analysis(?::uuid,?::uuid,?::jsonb,?) AS result",id,lease,body,error));
        }catch(WorkflowFailure e){throw e;}catch(Exception e){throw new WorkflowFailure("ANALYSIS_STORE_FAILED",503);}
    }
    public void process(UUID id){
        var claim=claim(id);if(!Boolean.TRUE.equals(claim.get("claimed")))return;
        UUID lease=UUID.fromString(claim.get("lease_token").toString());
        try{finish(id,lease,remote("/v1/analyze",claim.get("snapshot")),null);}
        catch(RuntimeException e){finish(id,lease,null,"ANALYSIS_SERVICE_UNAVAILABLE");}
    }
    public Map<String,Object> remote(String path,Object payload){
        if(token.length()<32)throw new WorkflowFailure("ANALYSIS_NOT_CONFIGURED",503);
        if(!Set.of("/v1/analyze","/v1/model").contains(path))throw new IllegalArgumentException();
        try {
            var request=HttpRequest.newBuilder(URI.create("http://127.0.0.1:18000"+path)).timeout(Duration.ofSeconds(8)).header("Authorization","Bearer "+token);
            if(payload==null)request.GET();else request.header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(payload)));
            var response=http.send(request.build(),HttpResponse.BodyHandlers.ofString());
            if(response.statusCode()!=200 || response.body().length()>1000000)throw new WorkflowFailure("ANALYSIS_SERVICE_UNAVAILABLE",503);
            return json.readValue(response.body(),Map.class);
        }catch(InterruptedException e){Thread.currentThread().interrupt();throw new WorkflowFailure("ANALYSIS_INTERRUPTED",503);}
        catch(Exception e){throw new WorkflowFailure("ANALYSIS_SERVICE_UNAVAILABLE",503);}
    }
    void publish(UUID id){
        // Dedicated port only. A queue outage preserves the PG pending job for explicit retry.
        var client=io.lettuce.core.RedisClient.create(io.lettuce.core.RedisURI.Builder.redis("127.0.0.1",16380).withTimeout(Duration.ofSeconds(2)).build());
        client.setOptions(io.lettuce.core.ClientOptions.builder().socketOptions(io.lettuce.core.SocketOptions.builder().connectTimeout(Duration.ofSeconds(2)).build()).build());
        try(var connection=client.connect()){connection.sync().xadd("credit:analysis:v1:jobs",Map.of("job_id",id.toString()));}
        catch(RuntimeException ignored){/* Pending is visible; never fail finance or invent Redis success. */}
        finally{client.shutdown();}
    }
}
