package external.workstation.dto;

// 서버1 → 직원 웹: 이 PC의 이름과 상태
public record PcStateResponse(
        String name,                     // PC 이름, 인증서가 없으면 null
        String state                     // "등록", "해지", "미등록", "인증서 없음" 중 하나
) {
}