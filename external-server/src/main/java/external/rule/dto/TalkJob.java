package external.rule.dto;

// 서버1 → 서버3 일감 (대화 불러오기, 지우기)
public record TalkJob(
        TalkWork work,     // 할 일 (READ, DELETE)
        String room        // 대화방 번호 (직원 번호:사건 번호)
) {
}