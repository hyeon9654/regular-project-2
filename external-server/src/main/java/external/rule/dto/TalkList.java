package external.rule.dto;

import java.util.List;

// 서버3 → 서버1 결과(Redis), 서버1 → 직원 웹 (대화가 없거나 지웠으면 빈 목록)
public record TalkList(
        List<Talk> talks       // 오래된 것부터 순서대로
) {
}