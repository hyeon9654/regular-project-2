package internal.ledger.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

// 거래 결과 묻는 값 (서버1 → 서버2, FIND_POSTING 본문)
public record PostingAsk(
        @NotNull Long accountId,    // 어느 계좌의 거래인지 (없으면 400)
        @NotBlank String requestNo  // 어느 요청의 결과인지 (없으면 400)
) {
}
