package internal.ledger;
import internal.ledger.dto.*;
import internal.account.CreditAccountStateRepository;
import java.util.*;
import javax.crypto.*;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

@Service @ConditionalOnProperty(name="fink.ledger.credit.enabled",havingValue="true")
public class CreditFundingService {
 private final CreditFundingApprovalRepository approvals;private final LedgerService ledger;
 private final LedgerAccountAuthentication authentication;private final CreditAccountStateRepository states;private final Environment env;
 public CreditFundingService(CreditFundingApprovalRepository approvals,LedgerService ledger,LedgerAccountAuthentication authentication,CreditAccountStateRepository states,Environment env){this.approvals=approvals;this.ledger=ledger;this.authentication=authentication;this.states=states;this.env=env;}
 @Transactional(isolation=Isolation.SERIALIZABLE,propagation=Propagation.REQUIRES_NEW)
 public CreditFundingResult execute(CreditFundingRequest request){UUID op=approvals.importSource(request);var prior=approvals.lookup(op);if(prior!=null)return prior;ledger.postCreditFunding(op,approvals);return approvals.lookup(op);}
 @Transactional(readOnly=true)
 public Map<String,Object> lookup(CreditFundingRequest request){UUID op=approvals.verifyLookup(request);
  var rejection=approvals.expiredNonexecutionProof(request);if(rejection!=null)return Map.of("state","REJECTED","proof",rejection);
  if(op==null)return Map.of("state","NOT_FOUND");var result=approvals.lookup(op);if(result!=null)return Map.of("state","SUCCEEDED","result",result,"posting",approvals.posting(op));
  String state=approvals.executionState(op);if(state.equals("SUCCEEDED")){result=approvals.lookup(op);if(result!=null)return Map.of("state","SUCCEEDED","result",result,"posting",approvals.posting(op));state="UNKNOWN";}
  return Map.of("state",state,"operationId",op);
 }
 @Transactional(readOnly=true)
 public Map<String,Object> account(long member,long account){return ledger.creditAccountState(member,account,states);}
 @Transactional
 public Map<String,Object> mandate(CreditFundingRequest.Mandate r){
  UUID id=approvals.checkMandate(r);long member=Long.parseLong(r.payload().get("memberId")),account=Long.parseLong(r.payload().get("accountId"));authentication.verify(member,account,r.password());
  String[] fields={"mandateId","contractId","partyId","memberId","accountId","credentialVersion","contractStartEpoch","contractEndEpoch","startsEpoch","endsEpoch","ceiling","conditionsVersion"};
  String body="FINK-INTEREST-MANDATE-V1";for(String field:fields)body+="|"+r.payload().get(field);
  try{
   byte[] key=Base64.getDecoder().decode(env.getProperty("fink.ledger.credit.auth-key-base64",""));if(key.length<32)throw new IllegalArgumentException();
   Mac mac=Mac.getInstance("HmacSHA256");mac.init(new SecretKeySpec(key,"HmacSHA256"));String hash=HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(body.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
   approvals.mandate(r,mac.doFinal(("FINK-MANDATE-AUTH-V1|"+hash).getBytes(java.nio.charset.StandardCharsets.UTF_8)),env.getProperty("fink.ledger.credit.auth-key-id",""));return Map.of("mandateId",id,"status","REGISTERED");
  }catch(Exception ignored){throw new LedgerException(LedgerErrorCode.ACCOUNT_AUTH_UNAVAILABLE);}
 }
 @Transactional public Map<String,String> revoke(CreditFundingRequest.Revocation r){approvals.revoke(r);return Map.of("status","REVOKED");}
 @Transactional
 public Map<String,Object> authorize(CreditFundingRequest request,String password){
  UUID op=approvals.importSource(request);var a=approvals.approval(op);long member=((Number)a.get("member_id")).longValue(),account=((Number)a.get("account_id")).longValue();
  var state=states.read(member,account);if(!"ACTIVE".equals(state.lifecycle()))throw new LedgerException(LedgerErrorCode.LEDGER_NOT_READY);
  authentication.verify(member,account,password);
  long expires=Math.min(java.time.Instant.now().getEpochSecond()+300,((java.sql.Timestamp)a.get("expires_at")).toInstant().getEpochSecond());
  try{
   byte[] key=Base64.getDecoder().decode(env.getProperty("fink.ledger.credit.auth-key-base64",""));if(key.length<32)throw new IllegalArgumentException();
   Mac mac=Mac.getInstance("HmacSHA256");mac.init(new SecretKeySpec(key,"HmacSHA256"));
   byte[] sig=mac.doFinal(("FINK-AUTH-V1|"+op+"|"+state.credentialVersion()+"|"+expires).getBytes(java.nio.charset.StandardCharsets.UTF_8));
   approvals.delegate(op,state.credentialVersion(),expires,sig,env.getProperty("fink.ledger.credit.auth-key-id",""));
   return Map.of("operationId",op,"expiresAt",java.time.Instant.ofEpochSecond(expires).toString());
  }catch(Exception ignored){throw new LedgerException(LedgerErrorCode.ACCOUNT_AUTH_UNAVAILABLE);}
 }
}
