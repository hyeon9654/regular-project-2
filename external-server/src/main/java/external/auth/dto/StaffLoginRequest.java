package external.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

// 직원 웹 → 서버1 POST /api/auth/staff/login
public record StaffLoginRequest(
        @NotBlank @Size(max = 20)        // 비면 거절, 20자 넘으면 거절 (표의 employee_no 길이)
        String employeeNo,               // 사번

        @NotBlank                        // 비면 거절
        String password                  // 비밀번호 (원래 값, 서버에서 해시와 비교만 하고 저장 안 함)
) {
}