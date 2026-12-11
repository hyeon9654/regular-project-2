package external.queue;

import lombok.Getter;

// 서버2가 실패로 답했을 때 ask 가 던지는 예외 (부른 쪽이 잡아서 자기 에러로 바꿈)
@Getter
public class QueueAnswerException extends RuntimeException {        // RuntimeException: throws 를 안 적어도 되는 예외

    private final int status;                                       // 서버2가 준 상태 숫자 (409 ...)
    private final String code;                                      // 서버2가 준 에러 코드 이름 (PHONE_TAKEN ...)

    public QueueAnswerException(QueueReply reply) {                  // 받은 실패 답 하나로 만든다
        super(reply.code() + " (" + reply.status() + ")");          // 로그에 찍힐 설명, 예: "PHONE_TAKEN (409)"
        this.status = reply.status();                               // 답에서 상태 숫자를 꺼내 담음
        this.code = reply.code();                                   // 답에서 코드 이름을 꺼내 담음
    }
}