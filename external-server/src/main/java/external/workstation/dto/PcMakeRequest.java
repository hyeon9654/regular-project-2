package external.workstation.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

// 직원 웹 → 서버1 POST /api/staff/pcs
public record PcMakeRequest(
        @NotBlank                                // 비면 거절
        @Pattern(regexp = "^[A-Z0-9-]{1,30}$")   // 영어 대문자·숫자·하이픈만, 30자까지
        String name                              // 새 PC 이름 (BANK-PC-003)
) {
}