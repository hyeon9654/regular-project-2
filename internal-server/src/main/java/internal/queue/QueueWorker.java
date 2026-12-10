package internal.queue;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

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
}