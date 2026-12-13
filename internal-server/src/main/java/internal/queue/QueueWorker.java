package internal.queue;

import internal.common.exception.BusinessException;
import internal.common.exception.CommonErrorCode;
import io.lettuce.core.RedisBusyException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.SmartLifecycle;
import org.springframework.dao.DataAccessException;
import org.springframework.data.domain.Range;
import org.springframework.data.redis.connection.stream.*;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;
import org.springframework.data.redis.connection.stream.Consumer;
import org.springframework.data.redis.connection.stream.StreamOffset;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

// 큐 일꾼: stream:ledger 에서 요청을 꺼내 처리기에 맡기고 답을 reply:id 에 넣는다
@Slf4j
@Component                                                              // 스프링이 만들어 둠
public class QueueWorker implements SmartLifecycle {    // 서버가 다 켜진 뒤 start(), 꺼질 때 stop() 을 불러 줌

    private final StringRedisTemplate redis;
    private final JsonMapper jsonMapper;                                // 꺼낸 글자 → QueueMessage, 답 → 글자
    private final int workerCount;                                      // 일꾼 몇 개를 띄울지
    private final Map<String, QueueHandler> handlers = new HashMap<>(); // 종류 글자 → 그 일을 맡은 처리기
    private static final String STREAM_KEY = "stream:ledger";         // 요청 스트림 이름 (서버1과 같아야 함)
    private static final String GROUP = "ledger-workers";             // 일꾼 그룹 이름
    private static final Duration TOO_LONG = Duration.ofSeconds(30);  // 맡은 지 이만큼 지나면 하다 만 것으로 봄
    private static final int MAX_TRY = 5;                             // 이만큼 해 봐도 안 되면 포기
    private static final String RESULT_KEY = "result:";               // 결과판 이름 앞부분 (뒤에 요청 번호)
    private static final Duration RESULT_KEEP = Duration.ofDays(7);   // 결과판에 남겨 둘 기간 (7일, 서버1 쪽지 KEEP_TIME과 같아야 함)
    private volatile boolean running = false;                         // 일꾼들이 계속 일할지 (끌 때 false)
    private ExecutorService pool;                                     // 일꾼 스레드 모음 (start때 만듦)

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

    // 처리 끝난 요청을 "끝났어요" 표시하고 스트림에서 지운다
    private void finish(RecordId recordId) {                             // 스트림 안의 요청 번호표
        redis.opsForStream().acknowledge(STREAM_KEY, GROUP, recordId);   // XACK: 처리 중 목록에서 빼기
        redis.opsForStream().delete(STREAM_KEY, recordId);               // XDEL: 내용도 지우기 (비밀번호 해시가 안 남게)
    }

    // 다른 일꾼이 하다 만 요청을 하나 가져와 처리한다 (takeOld = 오래된 것 가져오기)
    private void takeOld(String name) {
        PendingMessages olds = redis.opsForStream().pending(              // XPENDING: 처리 중 목록 보기
                STREAM_KEY, GROUP, Range.unbounded(), 1, TOO_LONG); // 전체에서, 30초 넘은 것 1개만
        if (olds.isEmpty()) {                                             // 하다 만 것이 없으면
            return;
        }
        PendingMessage old = olds.get(0);                                 // 하다 만 요청 하나 (번호표, 몇 번 꺼내졌는지)
        List<MapRecord<String, Object, Object>> records = redis.opsForStream().claim( // XCLAIM: 이제 내가 맡을게요
                STREAM_KEY, GROUP, name, TOO_LONG, old.getId());          // 다른 일꾼이 먼저 가져갔으면 빈 목록
        for (MapRecord<String, Object, Object> record : records) {        // 가져온 것이 있으면
            String raw = (String) record.getValue().get("message");       // 요청 글자
            if (old.getTotalDeliveryCount() >= MAX_TRY) {                 // 벌써 5번 꺼내졌으면
                giveUp(raw);                                              // 포기하고 실패 답
            } else {
                work(raw);                                                // 아니면 다시 해 보기
            }
            finish(record.getId());                                       // 포기했든 성공했든 정리
        }
    }

    // 일꾼 한 명이 하는 일: 꺼내고 → 처리하고 → 다시 꺼내기 (흐름표 1번)
    private void loop(String name) {
        while (running) {                                              // 끄라고 할 때까지 반복
            try {
                takeOld(name);                       // 하다 만 것부터 챙기고
                List<MapRecord<String, Object, Object>> records = redis.opsForStream().read( // XREADGROUP: 그룹 이름으로 꺼내기
                        Consumer.from(GROUP, name),                                  // 어느 팀의 누가 맡는지
                        StreamReadOptions.empty().count(1).block(Duration.ofSeconds(2)), // 한 개만, 없으면 2초 기다림
                        StreamOffset.create(STREAM_KEY, ReadOffset.lastConsumed())); // 아직 아무도 안 맡은 요청부터
                if (records != null && !records.isEmpty()) {                         // 2초 안에 꺼낸 게 있으면
                    MapRecord<String, Object, Object> record = records.get(0);       // 요청 한 줄 (번호표 + 칸들)
                    work((String) record.getValue().get("message"));                 // "message" 칸의 글자를 꺼내 처리하고 답 넣기
                    finish(record.getId());                                          // 다 끝난 뒤에만 지우기
                }                                             // 없으면(null) 다시 while 처음으로
            } catch (Exception e) {                                    // Redis가 꺼졌을 때 등
                log.error("큐에서 꺼내다 오류, 1초 쉬고 다시 시도", e);
                try {
                    Thread.sleep(1000);                           // 지금 스레드를 1초 멈춤 (오류 로그가 쏟아지지 않게)
                } catch (InterruptedException stop) {                  // 쉬는 중에 "그만"이라는 신호가 오면
                    Thread.currentThread().interrupt();                // 신호를 다시 표시해 두고
                    return;                                            // 일꾼 끝
                }
            }
        }
    }

    // 여러 번 해 봐도 안 된 요청에 실패 답을 남긴다
    private void giveUp(String raw) {
        QueueMessage message = readMessage(raw);                          // 글자 → 큐메시지
        if (message == null) {                                            // 깨진 요청이면
            return;                                                       // 답할 곳도 모르니 그냥 끝
        }
        log.error("{}번 해도 안 돼서 포기 id={} type={}", MAX_TRY, message.id(), message.type()); // 원인 찾게 로그
        QueueReply reply = QueueReply.fail(CommonErrorCode.INTERNAL_ERROR);   // 실패 답 만들기
        sendReply(message.id(), reply);                                       // 실패 답 넣기
        saveResult(message.id(), reply);                                      // 결과판에도 "실패" 적기
    }

    // 꺼낸 요청 한 줄을 처리하고 답을 넣는다
    private void work(String raw) {
        QueueMessage message = readMessage(raw);                          // 큐에서 큐메시지 형식으로 꺼내오기
        if (message == null) {
            return;
        }
        if (message.deadline() > 0 && System.currentTimeMillis() > message.deadline()) { // 마감이 있고(0이 아니고) 그 시각이 지났으면
            log.warn("마감이 지난 큐 요청 버림 id={}", message.id());
            return;
        }
        QueueHandler handler = handlers.get(message.type());              // 종류 글자로 처리기 찾기
        if (handler == null) {                                            // 맡은 처리기가 없으면
            sendReply(message.id(), QueueReply.fail(CommonErrorCode.UNKNOWN_TYPE)); // 400 답
            return;
        }
        QueueReply reply;                                                 // 보낼 답 (아래에서 채움)
        try {
            reply = handler.handle(message);                              // 5번: 처리기에 맡김 → 성공 답
        } catch (BusinessException e) {                                   // 업무 규칙에 걸림 (409 등)
            reply = QueueReply.fail(e.getErrorCode());                    // 그 에러 코드로 실패 답
        } catch (Exception e) {                                           // 예상 못 한 에러 (버그, DB 끊김)
            log.error("큐 요청 처리 중 오류 id={} type={}", message.id(), message.type(), e); // 원인 찾게 로그
            if (message.deadline() == 0) {                                // 마감 없는 요청이면
                throw e;                                                  // 답도 정리도 하지 않고 던짐 → 처리 중 목록에 남아 30초 뒤 다시
            }
            reply = QueueReply.fail(CommonErrorCode.INTERNAL_ERROR);      // 500 답
        }
        sendReply(message.id(), reply);                                   // 6번: 답 넣기
        if (message.deadline() == 0) {                                    // 마감 없는 요청이면
            saveResult(message.id(), reply);                              // 결과판에도 적어 둠 (늦게 묻는 고객용)
        }
    }

    // 답을 reply:id 에 넣고 30초 뒤 지워지게 한다
    private void sendReply(String id, QueueReply reply) {
        String key = "reply:" + id;                                             // 답을 넣을 자리 이름 (서버1이 이 이름으로 기다림)
        redis.opsForList().leftPush(key, jsonMapper.writeValueAsString(reply)); // opsForList: 리스트 명령 모음, leftPush = 줄의 왼쪽 끝에 넣어라, 큐형식
        redis.expire(key, Duration.ofSeconds(30));                              // 30초 뒤 자동으로 지움 (EXPIRE)

    }

    // 늦게 묻는 고객을 위해 결과를 결과판에 적어 둔다 (saveResult = 결과 적어 두기)
    private void saveResult(String id, QueueReply reply) {
        String key = RESULT_KEY + id;                                           // 결과판 이름 (예: result:abc-123)
        String json = jsonMapper.writeValueAsString(reply);                     // 답 → JSON 글자 (reply에 넣는 것과 같은 내용)
        redis.opsForValue().set(key, json, RESULT_KEEP);                        // opsForValue: 글자 하나 명령 모음, set = 적고 하루 뒤 자동 삭제 (SET ... EX)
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

    // 스트림에 일꾼 그룹을 만든다 (이미 있으면 넘어감)
    private void makeGroup() {
        try {
            redis.opsForStream().createGroup(STREAM_KEY, ReadOffset.from("0"), GROUP); // 그룹 만들기, "0" = 맨 처음 요청부터 읽음
            log.info("큐 그룹 만듦 {}", GROUP);
        } catch (DataAccessException e) {                                  // Redis·DB 오류를 묶은 예외
            if (e.getMostSpecificCause() instanceof RedisBusyException) {  // Lettuce 제공: "그룹이 이미 있음" 오류
                return;                                                    // 두 번째 켤 때부터는 이게 정상
            }
            log.error("큐 그룹 만들기 실패", e);                             // Redis가 꺼져 있을 때 등
        }
    }

    @Override
    public void start() {
        makeGroup();
        running = true;     // 서버시작
        pool = Executors.newFixedThreadPool(workerCount);       // 스레드 N개 만들어 두고 일을 나눠주는 도구
        for (int i = 0; i < workerCount; i++) {
            String name = "worker-" + (i + 1);   // 일꾼 이름 (worker-1 ~ worker-4)
            pool.submit(() -> loop(name));       // 이름을 주고 일 시키기
        }
        log.info("큐 일꾼 {}명 시작", workerCount);
    }

    @Override
    public void stop() {
        running = false;    // 섭종
        pool.shutdown();    // 새일 안받고 하던 한줄은 끝내게 함
        try {
            if (!pool.awaitTermination(5, TimeUnit.SECONDS)){   // 일꾼이 다 끝날 때까지 5초 기다리고
                pool.shutdownNow();                                    // 안끝나면 깨워서 멈추게 함
            }
        } catch (InterruptedException e) {
            pool.shutdownNow();
            Thread.currentThread().interrupt();
        }
        log.info("큐 일꾼 멈춤");
    }

    // 스프링 켜저있는지 물을때 답함
    @Override
    public boolean isRunning() {
        return running;
    }
}