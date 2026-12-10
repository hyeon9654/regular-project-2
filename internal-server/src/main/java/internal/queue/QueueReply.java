package internal.queue;

import internal.common.exception.ErrorCode;

// 처리 결과 한 줄 (서버2 → 서버1), reply:id 에 넣는다
public record QueueReply(
        int status,         // 결과 상태 숫자 (201, 409 ...) HTTP 응답과 같은 뜻
        String code,        // 실패했을 때 에러 코드 이름 (예: PHONE_TAKEN), 성공이면 비어 있음
        String message,     // 실패했을 때 앱에 보여 줄 문구, 성공이면 비어 있음
        String body         // 성공했을 때 돌려줄 내용 (JSON 글자), 실패면 비어 있음
) {

    // 성공 답 만들기: 상태 숫자와 본문만 채운다
    public static QueueReply ok(int status, String body) {
        return new QueueReply(status, null, null, body);       // 코드·문구는 비움
    }

    // 실패 답 만들기: 에러 코드 하나로 상태·코드·문구를 채운다
    public static QueueReply fail(ErrorCode errorCode) {
        return new QueueReply(
                errorCode.getStatus().value(),                  // HttpStatus.value(): 409 같은 숫자로 바꿈
                errorCode.name(),                               // 코드 이름 (enum 이름)
                errorCode.getMessage(),                         // 기본 문구
                null);                                          // 본문은 비움
    }
}