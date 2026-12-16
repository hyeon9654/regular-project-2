package external.workstation.dto;

import java.time.LocalDateTime;

// 서버1 → 직원 웹: PC 목록의 한 줄
public record PcResponse(
        String name,                     // PC 이름
        String state,                    // "등록" 또는 "해지"
        LocalDateTime changedAt          // 상태가 바뀐 시각
) {
}