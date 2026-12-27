package credit.integration;

import java.util.*;
import java.math.BigDecimal;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/** HTTP never holds financial locks. A committed, signed bank receipt is booked in one local transaction. */
public final class FinkBankBooking implements FinkFundingWorker.Bank {
    private final JdbcTemplate jdbc;private final TransactionTemplate tx;private final FinkPlatformClient client;
    private final FinkPlatformBoundary restrictions;
    private final JsonMapper json=JsonMapper.builder().build();
    public FinkBankBooking(JdbcTemplate jdbc,DataSourceTransactionManager manager,FinkPlatformClient client){this(jdbc,manager,client,java.time.Clock.systemUTC());}
    public FinkBankBooking(JdbcTemplate jdbc,DataSourceTransactionManager manager,FinkPlatformClient client,java.time.Clock clock){this.jdbc=jdbc;this.tx=new TransactionTemplate(manager);this.client=client;this.restrictions=new FinkPlatformBoundary(new FinkRestrictionReader(client,jdbc,clock),clock);}
    public FinkFundingWorker.FencedBooking booking(){return new FinkFundingWorker.FencedBooking(){
        public UUID commit(UUID token,FinkFundingWorker.Intent i,FinkFundingWorker.Posting p){return FinkBankBooking.this.commit(token,i,p);}
        public void reconcile(UUID token,FinkFundingWorker.Intent i,FinkFundingWorker.Posting p){FinkBankBooking.this.reconcile(token,i,p);}
        public void reject(UUID token,FinkFundingWorker.Intent i,FinkFundingWorker.Posting p){
            var proof=requireProof(p);
            tx.execute(s->{jdbc.queryForObject("SELECT credit.reject_expired_live_funding(?::uuid,?::uuid,?,?,?)",Object.class,token,i.id(),proof.get("payload"),Base64.getDecoder().decode(proof.get("signatureBase64").toString()),proof.get("keyId"));return null;});
        }
    };}
    public Map<String,Object> command(UUID id){
        var row=jdbc.queryForMap("SELECT payload::text,signature,key_id FROM credit.fink_funding_command WHERE intent_id=?",id);
        return Map.of("payload",json.readValue(row.get("payload").toString(),Map.class),"signatureBase64",Base64.getEncoder().encodeToString((byte[])row.get("signature")),"keyId",row.get("key_id"));
    }
    public FinkFundingWorker.Posting lookup(FinkFundingWorker.Intent i){
        var response=client.fundingLookup(command(i.id()));String state=Objects.toString(response.get("state"),"");
        if(state.equals("REJECTED")&&response.get("proof") instanceof Map<?,?> proof)
            return new FinkFundingWorker.Posting(FinkFundingWorker.Outcome.REJECTED,i.requestNo(),i.party(),i.account(),i.kind(),i.amount(),null,(Map<String,Object>)proof);
        if(state.equals("NOT_FOUND")||state.equals("NOT_EXECUTED"))return new FinkFundingWorker.Posting(FinkFundingWorker.Outcome.NOT_FOUND,null,null,0,null,null,null);
        if(!state.equals("SUCCEEDED")||!(response.get("result") instanceof Map<?,?> r)||!(r.get("proof") instanceof Map<?,?> proof))return new FinkFundingWorker.Posting(FinkFundingWorker.Outcome.UNKNOWN,null,null,0,null,null,null);
        // Metadata mismatch is rejected before SQL; the SQL function independently verifies signed payload/approvalHash.
        return new FinkFundingWorker.Posting(FinkFundingWorker.Outcome.SUCCEEDED,Objects.toString(r.get("requestNo")),UUID.fromString(Objects.toString(r.get("partyId"))),((Number)r.get("accountId")).longValue(),Objects.toString(r.get("kind")),i.amount(),Objects.toString(r.get("operationId")),(Map<String,Object>)proof);
    }
    public FinkFundingWorker.Posting submit(FinkFundingWorker.Intent i){
        var command=command(i.id());var payload=(Map<?,?>)command.get("payload");
        if(i.kind().equals("DRAW")||i.kind().equals("AUTO_INTEREST")&&new BigDecimal(payload.get("borrowLimit").toString()).signum()>0)restrictions.requireDrawEligibility(i.party(),i.account());
        else restrictions.requireRepaymentFunds(i.party(),i.account());
        jdbc.queryForObject("SELECT credit.require_live_submission(?::uuid)",Object.class,i.id());client.fundingExecute(command);return lookup(i);
    }
    public UUID commit(UUID token,FinkFundingWorker.Intent i,FinkFundingWorker.Posting p){
        var proof=requireProof(p);
        return tx.execute(s->jdbc.queryForObject("SELECT credit.commit_live_funding(?::uuid,?::uuid,?,?,?)",UUID.class,token,i.id(),proof.get("payload"),Base64.getDecoder().decode(proof.get("signatureBase64").toString()),proof.get("keyId")));
    }
    public void reconcile(UUID token,FinkFundingWorker.Intent i,FinkFundingWorker.Posting p){
        var proof=requireProof(p);tx.execute(s->{jdbc.queryForObject("SELECT credit.reconcile_live_funding(?::uuid,?::uuid,?,?,?)",Object.class,token,i.id(),proof.get("payload"),Base64.getDecoder().decode(proof.get("signatureBase64").toString()),proof.get("keyId"));return null;});
    }
    private Map<String,Object> requireProof(FinkFundingWorker.Posting p){
        if(p.proof()==null||!(p.proof().get("payload") instanceof String body)||body.length()>65536||!(p.proof().get("keyId") instanceof String)||!(p.proof().get("signatureBase64") instanceof String))throw FinkFundingWorker.unavailable();return p.proof();
    }
}
