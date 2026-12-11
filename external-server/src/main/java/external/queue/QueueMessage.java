package external.queue;

// 큐에 넣는 요청 한 줄 (서버1 → 서버2), 서버2의 QueueMessage와 칸이 같아야 함
public record QueueMessage(
        String id,          // 요청 번호 (UUID). 서버2가 답을 reply:id 에 넣음
        String type,        // 무슨 일인지 (QueueTypes 글자 하나)
        Long memberId,      // 누가 보낸 요청인지 (가입 전이면 null)
        String body,        // 실제 요청 내용 (DTO를 JSON 글자로 바꾼 것)
        long deadline       // 이 시각(밀리초)이 지나면 서버2가 처리하지 않고 버림
) {
}