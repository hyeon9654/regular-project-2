package external.account.dto;

// DB2 account metadata only; balances and copy availability have separate APIs.
public record AccountSummary(Long accountId, String accountNo) {}
