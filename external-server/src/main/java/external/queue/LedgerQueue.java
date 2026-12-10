package external.queue;

import external.common.exception.BusinessException;
import external.common.exception.InternalErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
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

    // JSON 글자를 type 모양 객체로 푼다. 비었거나 깨졌으면 502 (서버2 답이 이상함)
    private <T> T readJson(String text, Class<T> type) {
        if (text == null) {                                         // 풀 글자가 아예 없으면
            throw new BusinessException(InternalErrorCode.LEDGER_BAD_ANSWER);
        }
        try {
            T value = jsonMapper.readValue(text, type);             // 글자 → type 모양 객체
            if (value == null) {                                    // 글자가 "null" 이라 내용이 없으면
                throw new BusinessException(InternalErrorCode.LEDGER_BAD_ANSWER);
            }
            return value;                                           // 제대로 풀림
        } catch (JacksonException e) {                              // JSON 모양이 깨졌거나 칸 타입이 다름
            throw new BusinessException(InternalErrorCode.LEDGER_BAD_ANSWER);
        }
    }
}