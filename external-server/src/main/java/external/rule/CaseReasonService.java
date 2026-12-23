package external.rule;

import external.incident.explanation.ExplanationReader;
import external.rule.dto.CaseReason;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

// 사건의 소명을 서버3에 보낼 수 있게 챙기기
@Service
@RequiredArgsConstructor
public class CaseReasonService {

    private static final int MAX_LENGTH = 2000;         // 서버3에 보낼 소명 글의 최대 글자 수

    private final ExplanationReader explanationReader;  // DB에서 소명 꺼내기

    // 사건의 마지막 소명을 가려서 상자에 담기
    public CaseReason findReason(String caseNo) {
        ExplanationReader.LastExplanation last = explanationReader.findLast(caseNo);   // 마지막 소명 꺼내기
        if (last == null) {                                                            // 소명이 없으면
            return new CaseReason(null, null);                                         // 빈 상자 돌려주기
        }
        // 관계에서 번호 가리기
        String relation = TextHider.hide(last.relation(), last.toAccountNo(), last.accountNo());
        // 소명 글에서 번호 가리기
        String reason = TextHider.hide(last.reason(), last.toAccountNo(), last.accountNo());
        if (reason.length() > MAX_LENGTH) {                                            // 2,000자가 넘으면
            reason = reason.substring(0, MAX_LENGTH);                                  // 앞 2,000자만 남기기
        }
        return new CaseReason(relation, reason);                                       // 상자에 담아 돌려주기
    }
}