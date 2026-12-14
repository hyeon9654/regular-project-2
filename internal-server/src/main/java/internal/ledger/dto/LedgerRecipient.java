package internal.ledger.dto;

/** Public allowlist: no member ID, password hash, balance or recipient account ID. */
public record LedgerRecipient(String accountNo, String name) {}
