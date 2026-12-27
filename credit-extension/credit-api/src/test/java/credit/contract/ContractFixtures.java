package credit.contract;

import credit.contract.domain.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** Only tests create contract snapshots directly. No application creation API exists. */
final class ContractFixtures {
    static final Instant NOW = Instant.parse("2024-03-01T00:00:00Z");
    static LoanContract contract(String limit, String principal, String rate, int day, ContractStatus state,
                                 LocalDate start, LocalDate maturity) {
        return new LoanContract(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), new BigDecimal(limit),
                new BigDecimal(principal), state, start, maturity, new BigDecimal(rate), day, NOW, NOW, 0);
    }
    static LoanContract active(String principal) {
        return contract("500000", principal, "0.05", 15, ContractStatus.ACTIVE,
                LocalDate.of(2024,2,29), LocalDate.of(2025,2,28));
    }
}
