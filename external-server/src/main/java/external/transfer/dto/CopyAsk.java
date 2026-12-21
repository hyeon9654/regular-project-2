package external.transfer.dto;

// 사본 한 쪽 묻는 값 (서버1 → 서버2, COPY_ACCOUNTS·COPY_ENTRIES 본문, 서버2 CopyAsk와 칸 이름이 같아야 함)
public record CopyAsk(
        long after,                 // 이 번호 다음부터
        long upper,                 // 이 번호까지만
        int size                    // 한 번에 몇 줄까지
) {
}
