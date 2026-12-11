package internal.queue;

// 큐에서 꺼낸 요청 한 줄 (서버1 → 서버2)
public record QueueMessage(
        String id,          // 요청 번호 (UUID). 답을 넣을 자리 reply:id 에 씀
        String type,        // 무슨 일인지 (예: ADD_MEMBER). 이걸 보고 처리기를 고름
        Long memberId,      // 누가 보낸 요청인지 (회원 ID, 가입 전이면 비어 있음)
        String body,        // 실제 요청 내용 (JSON 글자 그대로, 처리기가 풀어 씀)
        long deadline       // 이 시각(밀리초)이 지나면 처리하지 않고 버림
) {
}