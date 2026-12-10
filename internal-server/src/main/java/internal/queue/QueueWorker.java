package internal.queue;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

// 큐 일꾼: queue:ledger 에서 요청을 꺼내 처리기에 맡기고 답을 reply:id 에 넣는다
@Slf4j
@Component                                                              // 스프링이 만들어 둠
public class QueueWorker {

    private final StringRedisTemplate redis;
    private final JsonMapper jsonMapper;                                // 꺼낸 글자 → QueueMessage, 답 → 글자
    private final int workerCount;                                      // 일꾼 몇 개를 띄울지
    private final Map<String, QueueHandler> handlers = new HashMap<>(); // 종류 글자 → 그 일을 맡은 처리기

    public QueueWorker(StringRedisTemplate redis,
                       JsonMapper jsonMapper,
                       List<QueueHandler> handlerList,                  // 스프링이 QueueHandler 빈을 모두 모아서 넘겨줌
                       @Value("${queue.worker-count:4}") int workerCount) { // 설정 값, 없으면 4
        this.redis = redis;                                             // 받은 도구를 필드에 담음
        this.jsonMapper = jsonMapper;
        this.workerCount = workerCount;
        for (QueueHandler handler : handlerList) {                      // 처리기를 하나씩 보면서
            handlers.put(handler.type(), handler);                      // 자기가 밝힌 종류 글자로 표에 넣음
        }
    }

    // 답을 reply:id 에 넣고 30초 뒤 지워지게 한다
    private void sendReply(String id, QueueReply reply) {
        String key = "reply:" + id;                                             // 답을 넣을 자리 이름 (서버1이 이 이름으로 기다림)
        redis.opsForList().leftPush(key, jsonMapper.writeValueAsString(reply)); // opsForList: 리스트 명령 모음, leftPush = 줄의 왼쪽 끝에 넣어라, 큐형식
        redis.expire(key, Duration.ofSeconds(30));                              // 30초 뒤 자동으로 지움 (EXPIRE)
    }

    // 꺼낸 글자를 QueueMessage 로 푼다. 깨졌거나 id 가 없으면 null (흐름표 2번)
    private QueueMessage readMessage(String raw) {
        try {
            QueueMessage message = jsonMapper.readValue(raw, QueueMessage.class); // 글자 → QueueMessage
            if (message == null || message.id() == null || message.id().isBlank()) { // 비었거나 답을 넣을 자리(id)를 모르면
                log.warn("큐 요청에 id 가 없어 버림");                              // 내용은 로그에 안 남김
                return null;                                                      // 버린다는 뜻
            }
            return message;                                                       // 제대로 풀림
        } catch (JacksonException e) {                                            // JSON 모양이 깨졌거나 칸 타입이 다름
            log.warn("큐 요청 JSON 이 깨져서 버림");
            return null;
        }
    }
}