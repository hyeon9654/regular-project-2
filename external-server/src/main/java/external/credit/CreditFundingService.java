package external.credit;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.security.core.Authentication;

@Service
public class CreditFundingService {
 private final CreditFundingClient bank;private final CreditIdentityController identities;private final CreditIdentityClient credit;
 private final external.transfer.LedgerCopyBatchStore copies;
 private final tools.jackson.databind.json.JsonMapper json=tools.jackson.databind.json.JsonMapper.builder().build();
 public CreditFundingService(CreditFundingClient bank,CreditIdentityController identities,CreditIdentityClient credit){this(bank,identities,credit,null);}
 @org.springframework.beans.factory.annotation.Autowired
 public CreditFundingService(CreditFundingClient bank,CreditIdentityController identities,CreditIdentityClient credit,external.transfer.LedgerCopyBatchStore copies){this.bank=bank;this.identities=identities;this.credit=credit;this.copies=copies;}
 public Map<String,Object> authorize(Authentication authentication,UUID contract,Map<String,Object> request,String password){
  var subject=identities.identity(authentication,"CUSTOMER");
  if(request==null||!(request.get("payload") instanceof Map<?,?> p)||!Long.toString(subject.id()).equals(p.get("memberId"))||!contract.toString().equals(p.get("contractId")))throw new CreditIdentityClient.Failure(403,"FORBIDDEN");
  var id=credit.resolve(subject);if(!Objects.toString(id.get("identityId")).equals(p.get("partyId")))throw new CreditIdentityClient.Failure(403,"FORBIDDEN");
  // The credit-owned query and bank signed approval independently validate the contract/account binding.
  credit.finance(subject,CreditIdentityClient.Operation.CONTRACT,contract,null);
  UUID operation;try{operation=UUID.fromString(Objects.toString(p.get("operationId")));}catch(Exception e){throw new CreditIdentityClient.Failure(400,"INVALID_INPUT");}
  var answer=bank.authorize(Map.of("request",request,"password",Objects.toString(password,"")));
  credit.finance(subject,CreditIdentityClient.Operation.FUNDING_AUTHORIZED,operation,null);return answer;
 }
 public Object result(Authentication authentication,UUID id){return credit.finance(identities.identity(authentication,"CUSTOMER"),CreditIdentityClient.Operation.FUNDING_RESULT,id,null);}
 public Map<String,Object> mandate(Authentication authentication,UUID cid,UUID mid,java.math.BigDecimal ceiling,String password){
  var subject=identities.identity(authentication,"CUSTOMER");
  var signed=(Map<String,Object>)credit.finance(subject,CreditIdentityClient.Operation.MANDATE,cid,Map.of("mandateId",mid,"ceiling",ceiling));
  var body=new LinkedHashMap<>(signed);body.put("password",Objects.toString(password,""));var answer=bank.mandate(body);
  credit.finance(subject,CreditIdentityClient.Operation.MANDATE_REGISTERED,cid,Map.of("mandateId",mid));return answer;
 }
 public Map<String,Object> revoke(Authentication authentication,UUID cid,UUID mid){var subject=identities.identity(authentication,"CUSTOMER");
  var signed=(Map<String,Object>)credit.finance(subject,CreditIdentityClient.Operation.MANDATE_REVOKE,cid,Map.of("mandateId",mid));return bank.revoke(signed);
 }
 public Object borrowConsent(Authentication authentication,UUID cid,boolean agree){return credit.finance(identities.identity(authentication,"CUSTOMER"),CreditIdentityClient.Operation.BORROW_CONSENT,cid,Map.of("agree",agree));}
 public Object customerRoute(Authentication a,CreditIdentityClient.Operation op,UUID id,Map<String,Object> body){return credit.finance(identities.identity(a,"CUSTOMER"),op,id,body);}
 public Object staffExtension(Authentication a,UUID id,Map<String,Object> body){return credit.finance(identities.identity(a,"STAFF"),CreditIdentityClient.Operation.EXTENSION_DECISION,id,body);}
 public Object staffRecovery(Authentication a,UUID id,Map<String,Object> body){return credit.finance(identities.identity(a,"STAFF"),CreditIdentityClient.Operation.FUNDING_RECOVER,id,body);}
 public Map<String,Object> execute(Map<String,Object> request){return bank.execute(request);}
 public Map<String,Object> lookup(Map<String,Object> request){
  var response=bank.lookup(request);
  if(!"SUCCEEDED".equals(response.get("state")))return response;
  try {
   if(copies==null||!(response.get("result") instanceof Map<?,?> result)||!(response.get("posting") instanceof List<?> posting)
     ||!(result.get("legs") instanceof List<?> legs)||!(request.get("payload") instanceof Map<?,?> payload))throw new IllegalArgumentException();
   for(String field:List.of("operationId","contractId","partyId","memberId","accountId","requestNo","kind"))
    if(!Objects.toString(payload.get(field),"").equals(Objects.toString(result.get(field),"")))throw new IllegalArgumentException();
   var entries=json.convertValue(posting,external.transfer.dto.LedgerPosting.Entry[].class);
   if(entries.length!=legs.size()||entries.length>2)throw new IllegalArgumentException();
   var references=new HashSet<String>();
   for(var entry:entries){
    if(entry.account()==null||entry.entryId()==null||entry.entryId()<=0||entry.amount()==null||entry.amount().signum()<=0
      ||!Objects.toString(result.get("accountId")).equals(Objects.toString(entry.account().accountId()))
      ||!Objects.toString(result.get("memberId")).equals(Objects.toString(entry.account().memberId()))
      ||!references.add(entry.txNo()))throw new IllegalArgumentException();
    var matching=legs.stream().filter(x->x instanceof Map<?,?> leg&&Objects.equals(leg.get("tx_no"),entry.txNo())).toList();
    if(matching.size()!=1)throw new IllegalArgumentException();
    var leg=(Map<?,?>)matching.get(0);
    String expected="CREDIT".equals(leg.get("kind"))?"입금":"DEBIT".equals(leg.get("kind"))?"출금":"";
    if(!expected.equals(entry.entryType())||entry.amount().compareTo(new java.math.BigDecimal(Objects.toString(leg.get("amount"))))!=0)throw new IllegalArgumentException();
   }
   if(entries.length>0){copies.accounts(Arrays.stream(entries).map(external.transfer.dto.LedgerPosting.Entry::account).distinct().toList());copies.entries(Arrays.asList(entries));}
   return response;
  }catch(RuntimeException failure){throw new CreditIdentityClient.Failure(503,"CREDIT_COPY_UNCONFIRMED");}
 }
}
