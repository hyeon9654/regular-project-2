package external.rule.dto;

// 서버1 → 서버3 일감 (사건 번호는 넣지 않고 비교 숫자만 넣음)
public record RuleJob(
        String question,           // 직원이 쓴 질문
        RuleKind kind,             // 고른 버튼 (AUTO, LAW, GUIDE)
        CaseFacts caseFacts,       // 사건 비교 숫자 (사건 화면이 아니면 null)
        CaseReason caseReason,     // 가린 고객 소명 (사건 화면이 아니면 null)
        CaseTrades caseTrades,      // 거래 목록 두 개 (사건 화면이 아니면 null)
        String room                // 대화방 번호 (직원 번호:사건 번호)
) {
}