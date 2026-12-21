package external.rule.dto;

import java.util.List;

// 서버3 → 서버1 결과(Redis), 서버1 → 직원 웹 답
public record RuleAskResponse(
        String answer,           // Gemini가 쓴 답 (서버3이 실패하면 null → 서버1이 502)
        List<RuleLaw> laws       // 도구가 찾은 조항 목록 (Gemini가 안 쓴 조항도 들어감)
) {
}