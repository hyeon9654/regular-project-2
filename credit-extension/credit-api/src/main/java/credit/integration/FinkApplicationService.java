package credit.integration;

import credit.identity.FinkIdentityAccess;
import credit.workflow.WorkflowFailure;
import java.math.BigDecimal;
import java.util.*;
import java.util.function.Supplier;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/** Actual Fink party/application persistence, separate from demo actors and cash accounts. */
@Service @Profile("fink-bridge")
public final class FinkApplicationService {
    private final JdbcTemplate jdbc;private final TransactionTemplate tx;private final FinkIdentityAccess actors;private final Environment env;
    private final JsonMapper json=JsonMapper.builder().build();
    public FinkApplicationService(JdbcTemplate jdbc,DataSourceTransactionManager manager,FinkIdentityAccess actors,Environment env){this.jdbc=jdbc;this.tx=new TransactionTemplate(manager);this.actors=actors;this.env=env;}
    String snapshot(Map<String,Object> value){
        if(value==null)throw new WorkflowFailure("PLATFORM_STATE_UNKNOWN",503);
        String encoded=json.writeValueAsString(value);if(encoded.length()>65536)throw new WorkflowFailure("INVALID_INPUT",400);return encoded;
    }
    public Map<String,Object> submit(FinkFinanceController.Application command){
        UUID actor=actors.customer();var identity=actors.identity();
        if(command==null||command.requestedLimit()==null||command.paymentDay()==null||command.accountId()==null)throw new WorkflowFailure("INVALID_INPUT",400);
        final BigDecimal cap,rate;
        try{cap=new BigDecimal(env.getRequiredProperty("credit.bridge.recommendation-cap"));rate=new BigDecimal(env.getRequiredProperty("credit.bridge.recommendation-rate"));}
        catch(Exception e){throw new WorkflowFailure("RECOMMENDATION_NOT_CONFIGURED",503);}
        String snapshot=snapshot(command.snapshot());
        return transaction(()->jdbc.queryForMap("SELECT * FROM credit.submit_fink_application(?::uuid,?,?::numeric,?,?::numeric,?::numeric,?::jsonb,?::timestamptz)",actor,command.accountId(),command.requestedLimit(),command.paymentDay(),cap,rate,snapshot,identity.expiresAt().toString()));
    }
    public Map<String,Object> review(UUID id,FinkFinanceController.Decision command){
        UUID staff=actors.approvingStaff();var identity=actors.identity();
        if(command==null||command.approve()==null||command.reason()==null)throw new WorkflowFailure("INVALID_INPUT",400);
        String evidence=Boolean.TRUE.equals(command.approve())?snapshot(command.snapshot()):null;
        return transaction(()->jdbc.queryForMap("SELECT * FROM credit.review_fink_application(?::uuid,?::uuid,?,?::numeric,?::numeric,?,?,?::timestamptz,?::jsonb)",staff,id,command.approve(),command.approvedLimit(),command.approvedRate(),command.reason(),identity.mayApprove(),identity.expiresAt().toString(),evidence));
    }
    <T> T transaction(Supplier<T> action){
        try{return tx.execute(status->action.get());}
        catch(DataAccessException e){
            for(Throwable cause=e;cause!=null;cause=cause.getCause())if(cause instanceof java.sql.SQLException sql){
                String first=Objects.toString(sql.getMessage(),"").split("[\\r\\n]",2)[0].replace("ERROR: ","");
                var codes=Map.ofEntries(Map.entry("CREDIT_FORBIDDEN",403),Map.entry("CREDIT_APPLICATION_NOT_FOUND",404),Map.entry("CREDIT_APPLICATION_STATE_CONFLICT",409),Map.entry("CREDIT_ACTIVE_CONTRACT_EXISTS",409),Map.entry("CREDIT_OPEN_APPLICATION_EXISTS",409),Map.entry("CREDIT_INVALID_INPUT",400),Map.entry("CREDIT_ELIGIBILITY_EXPIRED",422),Map.entry("CREDIT_PLATFORM_RESTRICTED",422),Map.entry("CREDIT_PLATFORM_STATE_UNKNOWN",503));
                if(codes.containsKey(first))throw new WorkflowFailure(first.substring(7),codes.get(first));
                if(sql.getSQLState()!=null&&sql.getSQLState().startsWith("23"))throw new WorkflowFailure("INVALID_INPUT",400);
            }
            throw new WorkflowFailure("PLATFORM_TRANSACTION_UNAVAILABLE",503);
        }
    }
}
