package external.transfer.dto;

// 거래 내역 묻는 값 (서버1 → 서버2, FIND_HISTORY 본문, 서버2 HistoryAsk와 칸 이름이 같아야 함)
public record HistoryAsk(
        Long accountId,             // 어느 계좌의 내역인지
        Long before,                // 이 거래 번호보다 앞의 것만 (첫 쪽이면 null)
        int size                    // 몇 줄까지
) {
}
