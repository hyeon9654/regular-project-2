package credit.repayment.domain;

import credit.drawdown.domain.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Immutable original result. Replay returns these original values even if balances later change. */
public record RepaymentResult(UUID operationId, UUID journalId, UUID contractId, UUID payoutAccountId,
        BigDecimal amount, BigDecimal principalAfter, BigDecimal availableAfter,
        BigDecimal depositBalanceAfter, long contractVersion, Instant executedAt) { }
