package credit.workflow;

import java.math.BigDecimal;
import java.sql.Date;
import java.time.*;
import java.util.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Bounded contract batches. PG leases and financial keys make retries safe across processes. */
public final class FinanceJobs {
    private static final Logger LOG=LoggerFactory.getLogger(FinanceJobs.class);
    final FinanceService f;
    private final credit.integration.FinkLiveFinanceService live;
    public FinanceJobs(FinanceService f){this.f=f;this.live=null;}
    private FinanceJobs(credit.integration.FinkLiveFinanceService live){this.f=null;this.live=live;}
    public static FinanceJobs forFink(credit.integration.FinkLiveFinanceService live){return new FinanceJobs(java.util.Objects.requireNonNull(live));}
    @org.springframework.scheduling.annotation.Scheduled(fixedDelayString="${credit.finance.poll-ms:30000}")
    public void scheduled(){tick();}
    public void tick() {
        if(live!=null){live.financeTick();return;}
        LocalDate today=LocalDate.now(f.clock);LocalTime time=LocalTime.now(f.clock);
        var contracts=f.s.rows("SELECT c.contract_id,c.member_id FROM credit.finance_enrollment e JOIN credit.loan_contract c USING(contract_id) WHERE c.status='ACTIVE' "
            +"ORDER BY coalesce((SELECT max(finished_at) FROM credit.finance_job j WHERE j.contract_id=c.contract_id),'epoch'::timestamptz),c.contract_id LIMIT 50");
        for(var row:contracts) {
            UUID cid=UUID.fromString(row.get("contract_id").toString()),actor=UUID.fromString(row.get("member_id").toString());
            if(!time.isBefore(LocalTime.of(0,5)))run(cid,today.minusDays(1),"DAILY",()->f.prepare(actor,cid));
            if(!time.isBefore(LocalTime.of(0,10)))run(cid,today,"RECOVER",()->{f.prepare(actor,cid);f.tryClose(cid);});
            if(!time.isBefore(LocalTime.of(9,0)))run(cid,today,"AUTO",()->f.payment(actor,cid,"AUTO",BigDecimal.ZERO,"auto:"+today));
            run(cid,today,"STATE",()->{
                f.state(cid);f.w.transaction(()->{f.s.one("SELECT credit.finance_notifications(?::uuid,?::date) AS result",cid,Date.valueOf(today));return null;});
            });
        }
    }
    void run(UUID cid,LocalDate day,String type,Runnable action) {
        UUID lease=UUID.randomUUID();
        boolean claimed=f.w.transaction(()->Boolean.TRUE.equals(f.s.jdbc.queryForObject("SELECT credit.claim_finance_job(?::uuid,?::date,?,?::uuid)",Boolean.class,cid,Date.valueOf(day),type,lease)));
        if(!claimed)return;
        String status="SUCCEEDED",error=null;
        try{action.run();}
        catch(WorkflowFailure e){status=e.status()>=500?"FAILED":"BLOCKED";error=e.code();}
        catch(RuntimeException e){status="FAILED";error="JOB_TECHNICAL_FAILURE";}
        final String outcome=status,code=error;
        try {f.w.transaction(()->f.s.one("SELECT credit.finish_finance_job(?::uuid,?::date,?,?::uuid,?,?) AS result",cid,Date.valueOf(day),type,lease,outcome,code));}
        catch(RuntimeException ignored){LOG.warn("credit_job outcome=lease_lost type={}",type);}
        if(error!=null)LOG.info("credit_job outcome={} type={} code={}",status,type,error);
    }
}
