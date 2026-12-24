package external.rule.dto;

import java.time.LocalDate;
import java.time.LocalDateTime;

// 이번 거래와 같은 계좌의 지난 거래를 비교한 숫자 (사건 번호, 계좌번호, 이름은 넣지 않음)
public record CaseFacts(
        String type,               // 이번 거래 종류 (입금, 출금, 이체)
        long amount,               // 이번 거래 금액
        LocalDateTime time,        // 이번 거래를 요청한 시각
        int pastCount,             // 비교한 지난 거래 수
        LocalDate firstDay,        // 가장 오래된 지난 거래 날짜 (없으면 null)
        Long averageAmount,        // 지난 거래 평균 금액 (없으면 null)
        Long maxAmount,            // 지난 거래 최대 금액 (없으면 null)
        int sameTimeCount,         // 같은 시간대에 한 지난 거래 수
        Integer sentCount,         // 같은 받는 계좌로 보낸 횟수 (이체가 아니면 null)
        int pastCaseCount,         // 전에 탐지된 사건
        int receivedCount,         // 이번 거래 전 24시간 안에 돈을 받은 횟수
        long receivedAmount        // 이번 거래 전 24시간 안에 받은 돈의 합 (없으면 0)
) {
}