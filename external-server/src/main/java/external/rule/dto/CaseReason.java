package external.rule.dto;

// 고객이 쓴 소명 (번호를 가린 글만 넣음, 사건 번호와 고객 이름 칸은 없음)
public record CaseReason(
        String relation,     // 받는 사람과의 관계 (소명이 없으면 null)
        String reason        // 고객이 쓴 소명 글 (소명이 없으면 null)
) {
}