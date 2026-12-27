package external.rule.dto;

import java.util.List;

// 서류 비교 결과 한 줄 (번호를 가린 글만 넣음)
public record PaperCheck(
        String item,            // 비교한 항목 (예: 이체 금액)
        String result,          // 결과 (일치, 불일치, 확인불가)
        String reason,          // 그렇게 본 이유
        List<String> quotes     // 서류에 적힌 문구들 (없으면 빈 목록)
) {
}