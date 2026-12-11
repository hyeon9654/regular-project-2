package external.transfer;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import external.transfer.dto.LedgerPosting;
import java.util.Optional;

// Test entry point only; never component-scanned by the production application.
@RestController
public class CopySyncFixture {
    private final Optional<LedgerCopySync> sync;
    private final TransferJournal journal;
    private final TransactionTemplate transaction;
    public CopySyncFixture(Optional<LedgerCopySync> sync, JdbcTemplate jdbc, TransferRepository repository,
                           PlatformTransactionManager manager) {
        this.sync = sync;
        this.journal = new TransferJournal(jdbc, repository);
        this.transaction = new TransactionTemplate(manager);
    }
    @GetMapping("/api/customer/transfers/test/copy-sync")
    public Object run() { return sync.orElseThrow().synchronize(); }
    @PostMapping("/api/customer/transfers/test/copy-posting")
    public Object complete(@RequestBody LedgerPosting posting) {
        return transaction.execute(status -> journal.complete(7L, posting));
    }
}
