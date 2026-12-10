package external.queue;

import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;

// 서버2에 일을 맡기고 답을 기다리는 곳 (Redis 큐로 묻고 답 받기)
@Component                                                          // 스프링이 만들어 둠 → 각 SendService가 받아 씀
@RequiredArgsConstructor
public class LedgerQueue {

    private static final String QUEUE_KEY = "queue:ledger";         // 요청 줄 이름 (서버2와 같아야 함)
    private static final String REPLY_KEY = "reply:";               // 답 자리 이름 앞부분 (뒤에 요청 번호를 붙임)
    private static final Duration WAIT = Duration.ofSeconds(5);

    private final StringRedisTemplate redis;
    private final JsonMapper jsonMapper;                            // 객체 ↔ JSON 글자
}