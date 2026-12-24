package external.rule.dto;

import java.util.List;

// 사건 하나에서 찾은 거래 목록 두 개
public record CaseTrades(
        List<Trade> dayTrades,    // 이번 거래 전 24시간 안의 입출금 (없으면 빈 목록)
        List<Trade> sentTrades    // 같은 받는 계좌로 보낸 기록 (없으면 빈 목록, 이체가 아니면 null)
) {
}