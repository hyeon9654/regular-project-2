package external.credit;

import java.math.BigDecimal;
import java.util.*;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

/** Snapshot fields are built server-side. Neither member IDs nor eligibility flags are accepted from browsers. */
@RestController
public class CreditPlatformSnapshotController {
    public record Application(BigDecimal requestedLimit,Integer paymentDay,Long accountId) {}
    public record Decision(Boolean approve,BigDecimal approvedLimit,BigDecimal approvedRate,String reason) {}
    private final CreditIdentityController identities;private final CreditIdentityClient client;private final CreditPlatformSnapshotService platform;
    public CreditPlatformSnapshotController(CreditIdentityController identities,CreditIdentityClient client,CreditPlatformSnapshotService platform){this.identities=identities;this.client=client;this.platform=platform;}
    @GetMapping("/api/customer/credit/platform") public CreditPlatformSnapshotService.Snapshot snapshot(Authentication a){return platform.read(identities.identity(a,"CUSTOMER").id());}
    @PostMapping("/api/customer/credit/applications") public Object apply(Authentication a,@RequestBody Application body){
        var actor=identities.identity(a,"CUSTOMER");
        if(body==null||body.requestedLimit()==null||body.paymentDay()==null||body.accountId()==null||body.accountId()<=0)throw new CreditIdentityClient.Failure(400,"INVALID_INPUT");
        var snapshot=platform.read(actor.id());
        if(snapshot.accounts().stream().noneMatch(x->x.accountId()==body.accountId()))throw new CreditIdentityClient.Failure(404,"ACCOUNT_NOT_FOUND");
        return client.finance(actor,CreditIdentityClient.Operation.APPLY,null,Map.of("requestedLimit",body.requestedLimit(),"paymentDay",body.paymentDay(),"accountId",body.accountId(),"snapshot",snapshot));
    }
    @PostMapping("/api/staff/credit/applications/{id}/decision") public Object decision(Authentication a,@PathVariable UUID id,@RequestBody Decision body){
        var actor=identities.identity(a,"STAFF");
        if(!"TEAM_LEADER".equals(actor.grade()))throw new CreditIdentityClient.Failure(403,"FORBIDDEN");
        if(body==null||body.approve()==null||body.reason()==null||body.reason().isBlank()||body.reason().length()>1000||Boolean.TRUE.equals(body.approve())&&(body.approvedLimit()==null||body.approvedRate()==null))throw new CreditIdentityClient.Failure(400,"INVALID_INPUT");
        var payload=new HashMap<String,Object>();payload.put("approve",body.approve());payload.put("approvedLimit",body.approvedLimit());payload.put("approvedRate",body.approvedRate());payload.put("reason",body.reason());
        if(body.approve()){
            var value=client.finance(actor,CreditIdentityClient.Operation.STAFF_APPLICATION,id,null);
            if(!(value instanceof Map<?,?> app)||!(app.get("platform_subject") instanceof Number subject))throw new CreditIdentityClient.Failure(503,"CREDIT_PLATFORM_UNAVAILABLE");
            payload.put("snapshot",platform.read(subject.longValue()));
        }
        return client.finance(actor,CreditIdentityClient.Operation.DECISION,id,payload);
    }
    @ExceptionHandler(CreditIdentityClient.Failure.class) ResponseEntity<Map<String,String>> failure(CreditIdentityClient.Failure e){return ResponseEntity.status(e.status).body(Map.of("code",e.code,"message","Credit platform request could not be completed"));}
}
