package credit.workflow;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.util.*;

/** Purpose/member/application/approved-condition/terms-bound HMAC; plaintext is delivery-only. */
public final class AgreementService {
    private final WorkflowService workflow;
    private final SmsSender sender;
    private final byte[] pepper;
    private final SecureRandom random=new SecureRandom();
    public AgreementService(WorkflowService workflow,SmsSender sender,String pepper) {
        if(pepper==null || pepper.length()<32) throw new IllegalArgumentException("OTP secret is not configured");
        this.workflow=workflow; this.sender=sender; this.pepper=pepper.getBytes(StandardCharsets.UTF_8);
    }
    public Map<String,Object> consent(UUID actor,UUID app,UUID conditions,String terms) {
        return workflow.transaction(()->workflow.store.one("SELECT * FROM credit.accept_terms(?::uuid,?::uuid,?::uuid,?)",actor,app,conditions,terms));
    }
    public Map<String,Object> request(UUID actor,UUID app) {
        return workflow.transaction(()->{
            var consent=workflow.store.one("SELECT * FROM credit.application_consent WHERE application_id=? AND member_id=?",app,actor);
            UUID challenge=UUID.randomUUID();
            String code=String.format(java.util.Locale.ROOT,"%06d",random.nextInt(1_000_000));
            var result=workflow.store.one("SELECT * FROM credit.issue_agreement_otp(?::uuid,?::uuid,?::uuid,?)",
                actor,app,challenge,verifier(actor,app,challenge,consent,code));
            sender.send(challenge,code); // Delivery failure rolls back issuance; no plaintext response/log.
            return result;
        });
    }
    public Map<String,String> verify(UUID actor,UUID app,UUID challenge,String code) {
        String outcome=workflow.transaction(()->{
            var consent=workflow.store.one("SELECT * FROM credit.application_consent WHERE application_id=? AND member_id=?",app,actor);
            String candidate=verifier(actor,app,challenge,consent,code==null?"":code);
            return workflow.store.jdbc.queryForObject("SELECT credit.verify_agreement_otp(?::uuid,?::uuid,?::uuid,?)",String.class,actor,app,challenge,candidate);
        });
        // Crucial: throw only after the failure counter transaction commits.
        if(!"VERIFIED".equals(outcome)) throw new WorkflowFailure(outcome,422);
        return Map.of("status","VERIFIED");
    }
    public Map<String,Object> activate(UUID actor,UUID app,UUID challenge,UUID conditions) {
        return workflow.transaction(()->workflow.store.one("SELECT * FROM credit.activate_application(?::uuid,?::uuid,?::uuid,?::uuid)",actor,app,challenge,conditions));
    }
    String verifier(UUID actor,UUID app,UUID challenge,Map<String,Object> consent,String code) {
        return verifierForPurpose("CREDIT_AGREEMENT",actor,app,challenge,consent,code);
    }
    String verifierForPurpose(String purpose,UUID actor,UUID app,UUID challenge,Map<String,Object> consent,String code) {
        try {
            Mac mac=Mac.getInstance("HmacSHA256"); mac.init(new SecretKeySpec(pepper,"HmacSHA256"));
            String bound=purpose+"|"+actor+"|"+app+"|"+challenge+"|"+consent.get("conditions_version")+"|"+consent.get("terms_version")+"|"+code;
            return HexFormat.of().formatHex(mac.doFinal(bound.getBytes(StandardCharsets.UTF_8)));
        } catch(java.security.GeneralSecurityException e) { throw new IllegalStateException("OTP cryptography unavailable"); }
    }
}
