package external.rule.dto;

import java.util.List;

// 서버1 → 서버3 일감 (사건 번호는 대화방 번호와 내 사건 목록에만 들어감)
public record RuleJob(
        String question,           // 직원이 쓴 질문
        RuleKind kind,             // 고른 버튼 (AUTO, LAW, GUIDE)
        CaseFacts caseFacts,       // 사건 비교 숫자 (사건 화면이 아니면 null)
        CaseReason caseReason,     // 가린 고객 소명 (사건 화면이 아니면 null)
        CaseTrades caseTrades,      // 거래 목록 두 개 (사건 화면이 아니면 null)
        List<MyCase> myCases,      // 급한 내 사건 5건 ([자동]이 아니면 null)
        String room                // 대화방 번호 (직원 번호:사건 번호)
) {
}