package external.queue;

// 서버2가 reply:id 에 넣은 답 한 줄 (서버2 → 서버1), 서버2의 QueueReply와 칸이 같아야 함
public record QueueReply(
        int status,         // 결과 상태 숫자 (201, 409 ...) HTTP 응답과 같은 뜻
        String code,        // 실패했을 때 에러 코드 이름 (예: PHONE_TAKEN), 성공이면 null
        String message,     // 실패했을 때 문구, 성공이면 null
        String body         // 성공했을 때 내용 (JSON 글자), 실패면 null
) {
}