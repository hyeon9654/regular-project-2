package external.transfer.dto;

// 거래 결과 묻는 값 (서버1 → 서버2, FIND_POSTING 본문, 서버2 PostingAsk와 칸 이름이 같아야 함)
public record PostingAsk(
        Long accountId,             // 어느 계좌의 거래인지
        String requestNo            // 어느 요청의 결과인지
) {
}
