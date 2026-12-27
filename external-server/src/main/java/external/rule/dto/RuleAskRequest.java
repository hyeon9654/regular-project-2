package external.rule.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

// 직원 웹 → 서버1 POST /api/staff/rules/ask, 서버1 → 서버3 일감(payload)에도 그대로 씀
public record RuleAskRequest(
        @NotBlank @Size(max = 500)       // 비면 거절, 500자 넘으면 거절 (400 INVALID_INPUT)
        String question,                  // 직원이 묻는 규정 질문
        RuleKind kind,                   // 고른 버튼
        @Size(max = 20)                  // 20자 넘으면 거절 (400)
        String caseNo                    // 지금 보는 사건 번호 (사건 화면이 아니면 null)

) {
}