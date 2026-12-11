package external.transfer;

import external.transfer.dto.LedgerPosting;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;

@Service
@RequiredArgsConstructor
public class LedgerCopyBatchStore {
    private final JdbcTemplate jdbc;
    public record Counts(long inserted, long matched) {}

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Counts accounts(List<LedgerPosting.Account> rows) {
        var writer = new LedgerCopyWriter(jdbc);
        long inserted = 0;
        for (var row : rows) inserted += writer.copyAccount(row);
        return new Counts(inserted, rows.size()-inserted);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Counts entries(List<LedgerPosting.Entry> rows) {
        var writer = new LedgerCopyWriter(jdbc);
        long inserted = 0;
        long matched = 0;
        // Verify the source account again, without replacing any existing fields.
        for (var row : rows) {
            inserted += writer.copyAccount(row.account());
            int entryInserted = writer.copyEntry(row);
            inserted += entryInserted;
            matched += 1 - entryInserted;
        }
        return new Counts(inserted, matched);
    }
}
