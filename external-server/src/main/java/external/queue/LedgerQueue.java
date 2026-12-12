package external.queue;

import external.common.exception.BusinessException;
import external.common.exception.InternalErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;

// 서버2에 일을 맡기고 답을 기다리는 곳 (Redis 큐로 묻고 답 받기)
@Component                                                          // 스프링이 만들어 둠 → 각 SendService가 받아 씀
@RequiredArgsConstructor
public class LedgerQueue {

    private static final String STREAM_KEY = "stream:ledger";       // 요청 스트림 이름 (서버2와 같아야 함)
    private static final String REPLY_KEY = "reply:";               // 답 자리 이름 앞부분 (뒤에 요청 번호를 붙임)
    private static final Duration WAIT = Duration.ofSeconds(5);

    private final StringRedisTemplate redis;
    private final JsonMapper jsonMapper;                            // 객체 ↔ JSON 글자

    // 서버2에 일을 맡기고 답을 받는다. 성공이면 answerType 모양으로 돌려주고, 실패 답이면 QueueAnswerException
    public <T> T ask(String type, Long memberId, Object request, Class<T> answerType) {
        String id = UUID.randomUUID().toString();
        long deadline = System.currentTimeMillis() + WAIT.toMillis();               // 마감 = 지금 + 5초 (밀리초)
        QueueMessage message = new QueueMessage(id, type, memberId,
                jsonMapper.writeValueAsString(request), deadline);                  // 1. 봉투 만들기 (본문은 DTO → JSON 글자)
        String raw = jsonMapper.writeValueAsString(message);                        // 봉투 → 글자 (Redis는 글자만 저장)
        String answer;                                                              // 받은 답 글자 (아래에서 채움)
        try {
            RecordId recordId = redis.opsForStream().add(STREAM_KEY, Map.of("message", raw)); // 2. 장부에 한 줄 쓰고 번호표 받기 (XADD)
            answer = redis.opsForList().leftPop(REPLY_KEY + id, WAIT);          // 3. 내 답 자리에서 꺼내기, 없으면 5초까지 기다림 (BLPOP)
            if (answer == null) {                                                   // 4. 5초 안에 답이 안 옴
                redis.opsForStream().delete(STREAM_KEY, recordId);              // 내 요청을 장부에서 지우기 (XDEL)
                throw new BusinessException(InternalErrorCode.LEDGER_DOWN);
            }
        } catch (DataAccessException e) {                                           // Redis·DB 연결 실패를 묶은 예외
            throw new BusinessException(InternalErrorCode.LEDGER_DOWN);
        }
        QueueReply reply = readJson(answer, QueueReply.class);                      // 5. 답 글자 → QueueReply (깨졌으면 502)
        if (reply.status() >= 400) {                                                // 6. 서버2가 실패로 답함 (409 등)
            throw new QueueAnswerException(reply);                                  //    부른 쪽이 code 를 보고 자기 에러로 바꿈
        }
        return readJson(reply.body(), answerType);                                  // 8. 성공 본문 → 원하는 DTO
    }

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