package internal.queue;

// 큐 처리기가 지킬 약속: 일 종류 하나를 맡아서 처리하고 답을 돌려준다
public interface QueueHandler {

    String type();                              // 내가 맡은 일 종류 (QueueTypes 의 글자 하나)

    QueueReply handle(QueueMessage message);    // 요청 한 줄을 처리하고 답을 만든다
    // 업무 규칙에 걸리면 BusinessException 을 던지고, 답은 일꾼이 만든다
}