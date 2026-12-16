package external.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

// 직원 웹 → 서버1 POST /api/auth/staff/otp
public record StaffOtpRequest(
        @NotBlank                        // 비면 거절
        String employeeNo,               // 사번 (비번 단계와 같은 사번)

        @NotBlank @Pattern(regexp = "\\d{6}")   // 숫자 6자리만 허용
        String code                      // 문자로 받은 인증번호
) {
}