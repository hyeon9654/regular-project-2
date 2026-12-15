package external.workstation.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

// 직원 웹 → 서버1 POST /api/staff/pcs/stop
public record PcStopRequest(
        @NotBlank
        @Size(max = 30)        // 비면 거절, 30자 넘으면 거절 (표의 device_name 길이)
        String name                      // 해지할 PC 이름
) {
}