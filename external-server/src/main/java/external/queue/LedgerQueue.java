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
import java.util.Optional;
import java.util.UUID;

// 서버2에 일을 맡기고 답을 기다리는 곳 (Redis 큐로 묻고 답 받기)
@Component                                                          // 스프링이 만들어 둠 → 각 SendService가 받아 씀
@RequiredArgsConstructor
public class LedgerQueue {

    private static final String STREAM_KEY = "stream:ledger";       // 요청 스트림 이름 (서버2와 같아야 함)
    private static final String REPLY_KEY = "reply:";               // 답 자리 이름 앞부분 (뒤에 요청 번호를 붙임)
    private static final Duration WAIT = Duration.ofSeconds(5);
    private static final String RESULT_KEY = "result:";             // 결과판 이름 앞부분 (서버2와 같아야 함)
    private final StringRedisTemplate redis;
    private final JsonMapper jsonMapper;                            // 객체 ↔ JSON 글자

    // 서버2에 일을 맡기고 답을 받는다. 성공이면 answerType 모양으로 돌려주고, 실패 답이면 QueueAnswerException
    public <T> T ask(String type, Long memberId, Object request, Class<T> answerType) {
        String id = UUID.randomUUID().toString();
        long deadline = System.currentTimeMillis() + WAIT.toMillis();               // 마감 = 지금 + 5초 (밀리초)
        String answer = send(id, type, memberId, request, deadline);                // 넣고 기다리기
        if (answer == null) {                                                       // 5초 안에 답이 안 옴
            throw new BusinessException(InternalErrorCode.LEDGER_DOWN);             // 503 (장부에서는 send가 지움)
        }
        return readAnswer(answer, answerType);                                      // 5~8. 답 읽기 (실패 답이면 예외)
    }

    // 서버2에 꼭 남겨야 하는 일을 맡긴다. 5초 안에 끝나면 결과, 아니면 빈 상자 (submit = 제출하기)
    public <T> Optional<T> submit(String id, String type, Long memberId, Object request, Class<T> answerType) {
        String answer = send(id, type, memberId, request, 0);           // 마감 0 = 마감 없음 → 5초 지나도 장부에 남김
        if (answer == null) {                                            // 5초 안에 안 끝남
            return Optional.empty();
        }
        return Optional.of(readAnswer(answer, answerType));              // 끝났으면 결과를 상자에 담아 줌 (실패 답이면 예외)
    }

    // 서버2 결과판에서 결과를 찾는다. 아직 없으면 빈 상자, 실패였으면 QueueAnswerException (findResult = 결과 찾기)
    public <T> Optional<T> findResult(String id, Class<T> answerType) {
        String answer = redis.opsForValue().get(RESULT_KEY + id);        // result:요청번호 읽기 (GET, 읽어도 안 지워짐)
        if (answer == null) {                                            // 아직 서버2가 못 끝냄
            return Optional.empty();                                     // 빈 상자 = 처리 중
        }
        return Optional.of(readAnswer(answer, answerType));              // S3-1의 답 읽기 재사용 (실패 답이면 예외)
    }

    // 봉투를 장부에 넣고 5초까지 답을 기다린다. 답이 없으면 null (send = 보내기)
    private String send(String id, String type, Long memberId, Object request, long deadline) {
        QueueMessage message = new QueueMessage(id, type, memberId,
                jsonMapper.writeValueAsString(request), deadline);                  // 봉투 만들기 (본문은 DTO → JSON 글자)
        String raw = jsonMapper.writeValueAsString(message);                        // 봉투 → 글자 (Redis는 글자만 저장)
        RecordId recordId;                                                          // 장부 번호표
        try {
            recordId = redis.opsForStream().add(STREAM_KEY, Map.of("message", raw)); // 1. 장부에 한 줄 쓰기 (XADD)
        } catch (DataAccessException e) {                                           // 쓰다가 Redis 에러
            throw new BusinessException(InternalErrorCode.LEDGER_DOWN);             // 503
        }

        try {
            String answer = redis.opsForList().leftPop(REPLY_KEY + id, WAIT);   // 2. 답을 5초까지 기다리기 (BLPOP)
            if (answer == null && deadline > 0) {                                   // 답이 없고 마감 있는 요청이면
                redis.opsForStream().delete(STREAM_KEY, recordId);                  // 장부에서 지우기 (XDEL)
            }
            return answer;                                                          // 답 글자, 또는 null
        } catch (DataAccessException e) {                                           // 장부에 쓴 뒤 Redis 에러
            if (deadline == 0) {                                                    // 마감 없는 요청은 서버2가 나중에 처리함
                return null;                                                        // 에러 말고 "접수됨"으로 알림
            }
            throw new BusinessException(InternalErrorCode.LEDGER_DOWN);             // 마감 있는 요청은 전처럼 503
        }
    }

    // 답 글자를 풀어서, 성공이면 answerType 모양으로 돌려주고 실패 답이면 QueueAnswerException (readAnswer = 답 읽기)
    private <T> T readAnswer(String answer, Class<T> answerType) {
        QueueReply reply = readJson(answer, QueueReply.class);      // 답 글자 → QueueReply (깨졌으면 502)
        if (reply.status() >= 400) {                                 // 서버2가 실패로 답함 (409 등)
            throw new QueueAnswerException(reply);                   // 부른 쪽이 code 를 보고 자기 에러로 바꿈
        }
        return readJson(reply.body(), answerType);                   // 성공 본문 → 원하는 DTO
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