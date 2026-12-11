package internal.member.dto;

import jakarta.validation.constraints.*;

// 이메일·주소 바꾸기 요청 (서버1 → 서버2, 연락처는 따로)
public record InfoChangeRequest(
        @Email                                    // 이메일 모양인지 (비어 있으면 통과)
        @Size(max = 100)
        String email,                             // 새 이메일 (null 이면 비우기)

        @NotBlank
        @Size(max = 200)
        String address                            // 새 주소 (필수)
) {
}