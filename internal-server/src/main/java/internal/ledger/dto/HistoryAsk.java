package internal.ledger.dto;

import jakarta.validation.constraints.NotNull;

// 거래 내역 묻는 값 (서버1 → 서버2, FIND_HISTORY 본문)
public record HistoryAsk(
        @NotNull Long accountId,    // 어느 계좌의 내역인지 (없으면 400)
        Long before,                // 이 거래 번호보다 앞의 것만 (첫 쪽이면 비어 있음)
        int size                    // 몇 줄까지 (1~100은 원장 서비스가 검사)
) {
}
