package external.member.dto;

import jakarta.validation.constraints.*;

// 이메일·주소 바꾸기 요청 (앱 → 서버1)
public record InfoChangeRequest(
        @NotBlank
        @Pattern(regexp = "\\d{6}")               // 숫자 6자리
        String pin,                               // 간편비밀번호 (본인 확인용)

        @Email                                    // 이메일 모양인지 (null이면 통과)
        @Size(max = 100)
        String email,                             // 새 이메일 (null이면 비우기)

        @NotBlank
        @Size(max = 200)
        String address                            // 새 주소 (필수)
) {
}