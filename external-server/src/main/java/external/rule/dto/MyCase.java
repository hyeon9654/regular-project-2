package external.rule.dto;

import java.time.LocalDateTime;


// 내가 맡은 사건 한 건 (고객 이름과 계좌번호는 넣지 않음)
public record MyCase(
        String caseNo,             // 사건 번호 (Gemini에는 안 보냄)
        String stage,              // 지금 단계 (탐지, 소명도착 등)
        String risk,               // 위험 정도 (고위험, 저위험)
        long amount,               // 거래 금액
        LocalDateTime foundAt,     // 탐지된 시각
        LocalDateTime deadline     // 고객이 소명을 낼 기한 (내가 처리할 차례면 null)
) {
}