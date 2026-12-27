package external.rule.dto;

import java.time.LocalDateTime;

// 거래 한 건 (계좌번호, 메모, 이름은 넣지 않음)
public record Trade(
        LocalDateTime time,   // 거래한 시각
        String type,          // 거래 종류 (입금, 출금, 이체입금, 이체출금)
        long amount           // 금액
) {
}