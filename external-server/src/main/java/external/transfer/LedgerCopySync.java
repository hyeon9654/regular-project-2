package external.transfer;

import external.common.exception.BusinessException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicBoolean;

@Component
@ConditionalOnProperty(name="fink.ledger.copy-sync.enabled", havingValue="true")
public class LedgerCopySync {
    private static final Logger log = LoggerFactory.getLogger(LedgerCopySync.class);
    private final LedgerClient client;
    private final LedgerCopyBatchStore store;
    private final int size;
    private final AtomicBoolean running = new AtomicBoolean();
    public LedgerCopySync(LedgerClient client, LedgerCopyBatchStore store,
                          @Value("${fink.ledger.copy-sync.page-size:200}") int size) {
        if (size < 1 || size > 500) throw new IllegalArgumentException("copy page size must be 1..500");
        this.client=client; this.store=store; this.size=size;
    }
    public record Result(boolean success, boolean skipped, long accounts, long entries,
                         long inserted, long matched, long mismatches, long errors) {}

    @Scheduled(cron="0 0 0 * * *", zone="Asia/Seoul")
    @Transactional(propagation=Propagation.NOT_SUPPORTED)
    public Result synchronize() {
        if (!running.compareAndSet(false,true)) {
            log.info("ledger-copy skipped reason=already-running");
            return new Result(false,true,0,0,0,0,0,0);
        }
        Instant start=Instant.now();
        long accounts=0, entries=0, inserted=0, matched=0, mismatches=0, errors=0;
        boolean success=false;
        log.info("ledger-copy start={}",start);
        try {
            var bounds=client.copyBounds();
            long cursor=0;
            while (cursor < bounds.accountUpper()) {
                var rows=client.copyAccounts(cursor,bounds.accountUpper(),size);
                accounts+=rows.size();
                if (rows.isEmpty()) break;
                var count=store.accounts(rows);
                inserted+=count.inserted(); matched+=count.matched();
                cursor=rows.get(rows.size()-1).accountId();
            }
            cursor=0;
            while (cursor < bounds.entryUpper()) {
                var rows=client.copyEntries(cursor,bounds.entryUpper(),bounds.accountUpper(),size);
                entries+=rows.size();
                if (rows.isEmpty()) break;
                var count=store.entries(rows);
                inserted+=count.inserted(); matched+=count.matched();
                cursor=rows.get(rows.size()-1).entryId();
            }
            success=true;
        } catch (RuntimeException failure) {
            if (failure instanceof BusinessException business
                    && business.getErrorCode()==TransferErrorCode.LEDGER_COPY_MISMATCH) mismatches++;
            else errors++;
            // Exception messages can contain SQL parameters. Log only the category.
            log.warn("ledger-copy failed category={}",failure.getClass().getSimpleName());
        } finally {
            log.info("ledger-copy start={} end={} success={} accounts={} entries={} inserted={} matched={} mismatches={} errors={}",
                    start,Instant.now(),success,accounts,entries,inserted,matched,mismatches,errors);
            running.set(false);
        }
        return new Result(success,false,accounts,entries,inserted,matched,mismatches,errors);
    }
}
