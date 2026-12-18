package internal.ledger.dto;

import jakarta.validation.constraints.NotNull;

// 잔액 묻는 값 (서버1 → 서버2, FIND_BALANCE 본문)
public record BalanceAsk(
        @NotNull Long accountId     // 어느 계좌의 잔액인지 (없으면 400)
) {
}
