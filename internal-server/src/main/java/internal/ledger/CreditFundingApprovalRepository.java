package internal.ledger;
import internal.ledger.dto.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import tools.jackson.databind.json.JsonMapper;

@Repository @ConditionalOnProperty(name="fink.ledger.credit.enabled",havingValue="true")
public class CreditFundingApprovalRepository {
 private final JdbcTemplate jdbc;private final JsonMapper json=JsonMapper.builder().build();
 public CreditFundingApprovalRepository(JdbcTemplate jdbc){this.jdbc=jdbc;}
 public UUID importSource(CreditFundingRequest r){
  try {if(r==null||r.payload()==null||r.signatureBase64()==null||r.keyId()==null)throw new IllegalArgumentException();
   return jdbc.queryForObject("SELECT public.credit_import_authorization(?::jsonb,?,?)",UUID.class,json.writeValueAsString(r.payload()),Base64.getDecoder().decode(r.signatureBase64()),r.keyId());
  }catch(org.springframework.dao.DataAccessException e){throw e;}catch(Exception ignored){throw new LedgerException(LedgerErrorCode.INVALID_INPUT);}
 }
 public Map<String,Object> approval(UUID op){return jdbc.queryForMap("SELECT * FROM public.credit_funding_authorization WHERE operation_id=?",op);}
 public List<LedgerPosting.Entry> posting(UUID operation){
  return jdbc.query("""
   SELECT l.entry_id,l.tx_no,l.entry_type,l.amount,l.balance_after,l.counterparty_account_no,l.memo,l.created_at,
          a.account_id,a.account_no,a.member_id,a.created_at AS account_created_at
   FROM public.credit_funding_leg f JOIN public.credit_funding_result r USING(operation_id)
   JOIN public.ledger l ON l.tx_no=f.tx_no JOIN public.account a ON a.account_id=l.account_id
   WHERE f.operation_id=? ORDER BY l.entry_id
   """,(row,n)->new LedgerPosting.Entry(row.getLong("entry_id"),row.getString("tx_no"),
     new LedgerPosting.Account(row.getLong("account_id"),row.getString("account_no"),row.getLong("member_id"),row.getTimestamp("account_created_at").toLocalDateTime()),
     row.getString("entry_type"),row.getBigDecimal("amount"),row.getBigDecimal("balance_after"),row.getString("counterparty_account_no"),row.getString("memo"),row.getTimestamp("created_at").toLocalDateTime()),operation);
 }
 public Map<String,Object> expiredNonexecutionProof(CreditFundingRequest request){
  String body=jdbc.queryForObject("SELECT public.credit_expired_nonexecution_proof(?::jsonb,?,?)::text",String.class,json.writeValueAsString(request.payload()),Base64.getDecoder().decode(request.signatureBase64()),request.keyId());
  return body==null?null:json.readValue(body,Map.class);
 }
 public UUID checkMandate(CreditFundingRequest.Mandate r){return jdbc.queryForObject("SELECT public.credit_check_mandate_source(?::jsonb,?,?)",UUID.class,json.writeValueAsString(r.payload()),Base64.getDecoder().decode(r.signatureBase64()),r.keyId());}
 public void mandate(CreditFundingRequest.Mandate r,byte[] auth,String authKey){jdbc.queryForObject("SELECT public.credit_register_mandate(?::jsonb,?,?,?,?)",UUID.class,json.writeValueAsString(r.payload()),Base64.getDecoder().decode(r.signatureBase64()),r.keyId(),auth,authKey);}
 public void revoke(CreditFundingRequest.Revocation r){jdbc.queryForObject("SELECT public.credit_revoke_mandate(?::uuid,?,?)",Object.class,r.mandateId(),Base64.getDecoder().decode(r.signatureBase64()),r.keyId());}
 public UUID verifyLookup(CreditFundingRequest r){
  try{return jdbc.queryForObject("SELECT public.credit_lookup_funding(?::jsonb,?,?)",UUID.class,json.writeValueAsString(r.payload()),Base64.getDecoder().decode(r.signatureBase64()),r.keyId());}
  catch(org.springframework.dao.DataAccessException e){throw e;}catch(Exception ignored){throw new LedgerException(LedgerErrorCode.INVALID_INPUT);}
 }
 public Map<String,Object> lock(UUID op){return jdbc.queryForMap("SELECT * FROM public.credit_lock_funding(?::uuid)",op);}
 public String executionState(UUID op){return jdbc.queryForObject("SELECT public.credit_funding_execution_state(?::uuid)",String.class,op);}
 public void finish(UUID op,String tx){jdbc.queryForObject("SELECT public.credit_finish_funding(?::uuid,?::varchar)",Object.class,op,tx);}
 public java.math.BigDecimal autoCeiling(UUID op){return jdbc.queryForObject("SELECT least(a.amount,m.ceiling) FROM public.credit_funding_authorization a JOIN public.credit_interest_debit_mandate m ON m.mandate_id=(a.payload->>'mandateId')::uuid WHERE a.operation_id=?",java.math.BigDecimal.class,op);}
 public java.math.BigDecimal autoBorrow(UUID op){return jdbc.queryForObject("SELECT CASE WHEN to_timestamp((payload->>'observedEpoch')::bigint)<=clock_timestamp() AND clock_timestamp()-to_timestamp((payload->>'observedEpoch')::bigint)<interval '60 seconds' THEN (payload->>'borrowLimit')::numeric ELSE 0 END FROM public.credit_funding_authorization WHERE operation_id=?",java.math.BigDecimal.class,op);}
 public void finishAuto(UUID op,String credit,String debit,java.math.BigDecimal cash,java.math.BigDecimal borrow,java.math.BigDecimal paid,java.math.BigDecimal balance){jdbc.queryForObject("SELECT public.credit_finish_auto(?::uuid,?::varchar,?::varchar,?,?,?,?)",Object.class,op,credit,debit,cash,borrow,paid,balance);}
 public void delegate(UUID op,UUID credential,long expires,byte[] signature,String kid){jdbc.queryForObject("SELECT public.credit_register_delegation(?::uuid,?::uuid,?,?,?)",Object.class,op,credential,expires,signature,kid);}
 public CreditFundingResult lookup(UUID op){
  var rows=jdbc.queryForList("SELECT a.*,r.cash_used,r.borrowed,r.paid,r.balance_after,r.status,r.committed_at FROM public.credit_funding_authorization a JOIN public.credit_funding_result r USING(operation_id) WHERE operation_id=?",op);
  if(rows.isEmpty())return null;var r=rows.get(0);
  String encodedProof=jdbc.queryForObject("SELECT public.credit_result_proof(?::uuid)::text",String.class,op);
  Map<String,Object> proof=encodedProof==null?null:json.readValue(encodedProof,Map.class);
  return new CreditFundingResult(op,(UUID)r.get("contract_id"),(UUID)r.get("party_id"),((Number)r.get("member_id")).longValue(),((Number)r.get("account_id")).longValue(),(String)r.get("request_no"),(String)r.get("kind"),(String)r.get("status"),(java.math.BigDecimal)r.get("cash_used"),(java.math.BigDecimal)r.get("borrowed"),(java.math.BigDecimal)r.get("paid"),(java.math.BigDecimal)r.get("balance_after"),((java.sql.Timestamp)r.get("committed_at")).toInstant(),jdbc.queryForList("SELECT kind,request_no,tx_no,amount FROM public.credit_funding_leg WHERE operation_id=? ORDER BY kind",op),proof);
 }
}
