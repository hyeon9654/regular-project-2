package credit.contract;

import credit.contract.domain.ContractStatus;
import credit.contract.repository.ContractRepository;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ContractRepositorySafetyTest {
    @Test void rowLocksAndWritesRequireAnActualTransactionBeforeJdbcAccess() {
        JdbcTemplate jdbc=mock(JdbcTemplate.class);
        ContractRepository repository=new ContractRepository(jdbc);
        assertThatThrownBy(() -> repository.findForUpdate(UUID.randomUUID()))
                .hasMessage("CONTRACT_TRANSACTION_REQUIRED");
        assertThatThrownBy(() -> repository.saveTransition(ContractFixtures.active("0"),ContractStatus.CLOSED,Instant.now()))
                .hasMessage("CONTRACT_TRANSACTION_REQUIRED");
        verifyNoInteractions(jdbc);
    }
}
