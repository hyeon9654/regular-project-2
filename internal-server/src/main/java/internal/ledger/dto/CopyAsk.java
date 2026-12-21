package internal.ledger.dto;

// 사본 한 쪽 묻는 값 (서버1 → 서버2, COPY_ACCOUNTS·COPY_ENTRIES 본문)
public record CopyAsk(
        long after,                 // 이 번호 다음부터
        long upper,                 // 이 번호까지만 (동기화 시작 때 정한 끝)
        int size                    // 한 번에 몇 줄까지 (1~500)
) {
    // 값이 말이 안 되는지 (예전 컨트롤러의 검사와 같음)
    public boolean isWrong() {
        return after < 0 || upper < after || size < 1 || size > 500;
    }
}
