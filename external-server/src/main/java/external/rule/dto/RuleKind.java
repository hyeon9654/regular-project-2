package external.rule.dto;

// 직원이 고른 버튼 (서버3 rag_agent의 kind와 글자가 같아야 함)
public enum RuleKind {
    AUTO,     // 자동 (Gemini가 어디서 찾을지 고름)
    LAW,      // 법률 (법령에서 찾기)
    GUIDE     // 은행 업무 (가이드북에서 찾기)
}