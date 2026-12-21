package external.rule.dto;

// 서버3이 찾은 조항 하나 (서버3 rag_agent의 laws 한 칸과 이름이 같아야 함)
public record RuleLaw(
        String lawName,      // 법 이름 (통신사기피해환급법)
        String articleNo,    // 조항 번호 (제4조)
        String title,        // 조항 제목 (지급정지)
        String text,         // 조항 전체 글
        String lawDate,      // 시행일 ("2026-10-02", 화면에 그대로 보여 주므로 글자로 받음)
        double score         // 질문과 가까운 정도 (0.54)
) {
}