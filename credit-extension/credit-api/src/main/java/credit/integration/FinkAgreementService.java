package credit.integration;

import credit.identity.FinkIdentityAccess;
import credit.workflow.WorkflowFailure;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Purpose-specific OTP: only verifier in DB; code exists in memory/TLS, never response/log. */
public final class FinkAgreementService {
    private final JdbcTemplate jdbc;private final TransactionTemplate tx;private final FinkIdentityAccess actors;
    private final FinkPlatformClient client;private final FinkPlatformBoundary restrictions;private final Environment env;
    private final SecureRandom random=new SecureRandom();
    private java.time.Clock clock=java.time.Clock.systemUTC();
    public FinkAgreementService(JdbcTemplate jdbc,DataSourceTransactionManager manager,FinkIdentityAccess actors,FinkPlatformClient client,FinkPlatformBoundary restrictions,Environment env){this.jdbc=jdbc;tx=new TransactionTemplate(manager);this.actors=actors;this.client=client;this.restrictions=restrictions;this.env=env;}
    public FinkAgreementService(JdbcTemplate jdbc,DataSourceTransactionManager manager,FinkIdentityAccess actors,FinkPlatformClient client,FinkPlatformBoundary restrictions,Environment env,java.time.Clock clock){this(jdbc,manager,actors,client,restrictions,env);this.clock=clock;}
    String contact(UUID actor){
        if(!Boolean.TRUE.equals(jdbc.queryForObject("SELECT to_regprocedure('credit.fink_bind_otp_contact(uuid,uuid,text,timestamp with time zone)') IS NOT NULL",Boolean.class)))throw new WorkflowFailure("INTEGRATION_SCHEMA_NOT_READY",503);
        Long subject=jdbc.queryForObject("SELECT credit.fink_customer_subject(?::uuid)",Long.class,actor);var proof=client.snapshot(subject);
        try{var t=java.time.Instant.parse(Objects.toString(proof.get("observedAt"),""));
            if(!(proof.get("memberSubject") instanceof Number n)||n.longValue()!=subject||!"FINK_LIVE".equals(proof.get("source"))||!Boolean.TRUE.equals(proof.get("memberVerified"))||t.isAfter(clock.instant())||!t.isAfter(clock.instant().minusSeconds(60)))throw new IllegalArgumentException();
            String version=Objects.toString(proof.get("contactVersion"),"");if(!version.matches("[a-f0-9]{64}"))throw new IllegalArgumentException();return version;
        }catch(Exception ignored){throw new WorkflowFailure("CONTACT_PROOF_UNAVAILABLE",503);}
    }
    Map<String,Object> owned(UUID aid){UUID actor=actors.customer();if(!Boolean.TRUE.equals(jdbc.queryForObject("SELECT to_regclass('credit.fink_otp') IS NOT NULL",Boolean.class)))throw new WorkflowFailure("INTEGRATION_SCHEMA_NOT_READY",503);var rows=jdbc.queryForList("SELECT * FROM credit.fink_application_overview WHERE application_id=? AND member_id=?",aid,actor);if(rows.size()!=1)throw new WorkflowFailure("APPLICATION_NOT_FOUND",404);return rows.get(0);}
    static String agreementBody(String version, String body) {
        if ("FINK-EDU-CREDIT-2026-01".equals(version) &&
            "Educational Fink overdraft agreement. Conditions are bound to the approved application version. The one-year term begins on genuine activation. SMS is additional possession verification, not bank certificate signing or income verification. Funds and activation remain blocked until approved platform dependencies are ready.".equals(body)) {
            return "Fink! 교육용 마이너스통장 약정 안내\n\n승인된 신청 조건의 버전을 기준으로 약정합니다. 계약 기간 1년은 계약이 실제로 활성화된 날부터 시작합니다.\n\n문자 인증은 등록된 휴대전화의 소지 여부를 추가로 확인하는 절차입니다. 은행 인증서 전자서명이나 소득 확인을 대신하지 않습니다.\n\n승인된 회원·계좌·인증 및 자금 연동 등 필요한 서비스가 준비되고 검증될 때까지 계약 활성화와 자금 실행은 제한됩니다.";
        }
        return body;
    }
    public Map<String,Object> terms(UUID aid){
        var a=owned(aid);
        var terms=jdbc.queryForList("SELECT terms_version,body FROM credit.fink_terms WHERE active ORDER BY terms_version");
        for (var term : terms) {
            term.put("body", agreementBody(Objects.toString(term.get("terms_version"),""), Objects.toString(term.get("body"),"")));
        }
        var result = new LinkedHashMap<String,Object>();
        result.put("conditions", a);
        result.put("terms", terms);
        var challenges = jdbc.queryForList("SELECT challenge_id,expires_at FROM credit.fink_otp WHERE application_id=? AND identity_id=? AND conditions_version=? AND delivery_state='SENT' AND consumed_at IS NULL AND expires_at>clock_timestamp() AND challenge_id=(SELECT challenge_id FROM credit.fink_otp WHERE application_id=? ORDER BY issued_at DESC,challenge_id DESC LIMIT 1)", aid, actors.customer(), a.get("conditions_version"), aid);
        if (!challenges.isEmpty()) result.put("otpChallenge", challengeResponse(challenges.get(0)));
        return result;
    }
    static Map<String,Object> challengeResponse(Map<String,Object> metadata) {
        var result = new LinkedHashMap<String,Object>(metadata);
        result.put("challengeId", metadata.get("challenge_id"));
        result.put("expiresAt", metadata.get("expires_at"));
        return result;
    }
    public void consent(UUID aid,UUID version,String terms,boolean agree){owned(aid);if(!agree)throw new WorkflowFailure("CONSENT_REQUIRED",400);var actor=actors.customer();var expiry=actors.identity().expiresAt();tx.execute(s->{jdbc.queryForObject("SELECT credit.fink_accept_consent(?::uuid,?::uuid,?::uuid,?,?::timestamptz)",Object.class,actor,aid,version,terms,expiry.toString());return null;});}
    String verifier(UUID actor,UUID application,UUID version,String terms,UUID challenge,String code){
        return verifierForPurpose("FINK_CREDIT_AGREEMENT",actor,application,version,terms,challenge,code);
    }
    String verifierForPurpose(String purpose,UUID actor,UUID application,UUID version,String terms,UUID challenge,String code){
        if(!Set.of("FINK_CREDIT_AGREEMENT","FINK_CREDIT_EXTENSION").contains(purpose))throw new WorkflowFailure("INVALID_INPUT",400);
        String secret=env.getProperty("credit.bridge.otp-pepper","");if(secret.length()<32)throw new WorkflowFailure("OTP_NOT_CONFIGURED",503);
        try{Mac mac=Mac.getInstance("HmacSHA256");mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8),"HmacSHA256"));return HexFormat.of().formatHex(mac.doFinal((purpose+"|"+actor+"|"+application+"|"+version+"|"+terms+"|"+challenge+"|"+code).getBytes(StandardCharsets.UTF_8)));}
        catch(Exception ignored){throw new WorkflowFailure("OTP_NOT_CONFIGURED",503);}
    }
    public Map<String,Object> issue(UUID aid){
        var a=owned(aid);UUID actor=actors.customer();client.requireSmsReady();restrictions.requireDrawEligibility(actor,((Number)a.get("external_account_id")).longValue());String contactVersion=contact(actor);
        var consent=jdbc.queryForMap("SELECT conditions_version,terms_version FROM credit.fink_consent WHERE application_id=? AND identity_id=?",aid,actor);
        UUID version=(UUID)consent.get("conditions_version"),challenge=UUID.randomUUID();String terms=consent.get("terms_version").toString();
        String code=String.format(java.util.Locale.ROOT,"%06d",random.nextInt(1000000));String hash=verifier(actor,aid,version,terms,challenge,code);var expiry=actors.identity().expiresAt();
        Map<String,Object> metadata=tx.execute(s->jdbc.queryForMap("SELECT * FROM credit.fink_issue_otp(?::uuid,?::uuid,?::uuid,?,?::timestamptz)",actor,aid,challenge,hash,expiry.toString()));
        tx.execute(s->{jdbc.queryForObject("SELECT credit.fink_bind_otp_contact(?::uuid,?::uuid,?,?::timestamptz)",Object.class,actor,challenge,contactVersion,expiry.toString());return null;});
        try{Long subject=jdbc.queryForObject("SELECT credit.fink_customer_subject(?::uuid)",Long.class,actor);client.sms(subject,actor,aid,version,challenge,code);delivery(challenge,"SENT");}
        catch(Exception ignored){try{delivery(challenge,"UNKNOWN");}catch(Exception suppressed){/* no raw provider/OTP logging */}throw new WorkflowFailure("OTP_DELIVERY_UNCONFIRMED",503);}
        return challengeResponse(metadata);
    }
    void delivery(UUID id,String status){tx.execute(s->{jdbc.queryForObject("SELECT credit.fink_otp_delivery(?::uuid,?)",Object.class,id,status);return null;});}
    public String verify(UUID aid,UUID challenge,String code){
        owned(aid);if(code==null||!code.matches("[0-9]{6}"))throw new WorkflowFailure("INVALID_INPUT",400);
        UUID actor=actors.customer();String currentContact=contact(actor);var o=jdbc.queryForMap("SELECT conditions_version,terms_version,contact_version FROM credit.fink_otp WHERE challenge_id=? AND application_id=? AND identity_id=?",challenge,aid,actor);
        if(!currentContact.equals(o.get("contact_version")))throw new WorkflowFailure("CONTACT_CHANGED",422);
        String candidate=verifier(actor,aid,(UUID)o.get("conditions_version"),o.get("terms_version").toString(),challenge,code);var expiry=actors.identity().expiresAt();
        // Returning a status commits failed-attempt increments; do not throw inside the transaction.
        return tx.execute(s->jdbc.queryForObject("SELECT credit.fink_verify_otp(?::uuid,?::uuid,?::uuid,?,?::timestamptz,false)",String.class,actor,aid,challenge,candidate,expiry.toString()));
    }
}
