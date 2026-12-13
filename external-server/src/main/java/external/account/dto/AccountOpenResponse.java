package external.account.dto;

// 계좌 개설 응답 (서버1 → 앱)
public record AccountOpenResponse(
        String accountNo,                         // 계좌번호 (M18 화면에 표시)
        long balance,                             // 잔액 (새 계좌라 0)
        String requestId                          // 개설 요청번호 — 202일 때 앱이 이 번호로 "됐어요?"를 물음
) {
}