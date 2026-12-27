package external.rule.dto;

import java.util.List;

// 서류 분석 결과 전체 (번호를 가린 글만 넣음)
public record CasePapers(
        String state,                // 분석 상태 (DONE 끝남, WAIT 분석 중, FAIL 실패하거나 못 읽음, NONE 없음)
        String summary,              // 서류 내용 요약 (분석이 안 끝났으면 null)
        List<PaperCheck> checks      // 항목별 비교 결과 (분석이 안 끝났으면 빈 목록)
) {
}