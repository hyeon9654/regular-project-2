package external.rule.dto;

import java.util.List;

// 대화방의 말 하나 (서버3 history_pointer의 talks 한 칸과 이름이 같아야 함)
public record Talk(
        String role,           // 누가 한 말인지 (user = 직원, assistant = 도우미)
        String text,           // 말한 글
        List<RuleLaw> laws     // 답의 근거 조항 (직원 질문이면 빈 목록)
) {
}