package internal.account;

import internal.account.dto.AccountSummary;
import internal.ledger.LedgerRepository;
import internal.queue.QueueJson;
import internal.queue.QueueMessage;
import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class FindAccountsHandlerTest {
    @Test void usesOriginalOwnershipQueryAndPreservesFrozen() {
        var repository = mock(LedgerRepository.class);
        when(repository.findOwnedAccounts(7L)).thenReturn(List.of(new AccountSummary(1L, "110-1000", true)));
        try (var validators = Validation.buildDefaultValidatorFactory()) {
            var json = JsonMapper.builder().build();
            var handler = new FindAccountsHandler(repository, new QueueJson(json, validators.getValidator()));
            var answer = handler.handle(new QueueMessage("fixture", "FIND_ACCOUNTS", 7L, "{}", 0));
            var row = json.readTree(answer.body()).get(0);
            assertEquals(1L, row.get("accountId").asLong());
            assertTrue(row.get("frozen").asBoolean());
            assertFalse(row.has("passwordHash"));
            verify(repository).findOwnedAccounts(7L);
        }
    }
}
