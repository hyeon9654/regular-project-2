package external.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

// 직원 웹 → 서버1 POST /api/auth/staff/demo (체험 버튼, 비번 없음)
public record DemoLoginRequest(
        @NotBlank @Size(max = 20)        // 비면 거절, 20자 넘으면 거절
        String employeeNo                // 체험 계정 사번
) {
}
