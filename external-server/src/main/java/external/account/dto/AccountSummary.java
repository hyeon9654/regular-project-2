package external.account.dto;

// A null value means the ledger server did not supply a freeze status.
public record AccountSummary(Long accountId, String accountNo, Boolean frozen) {}
