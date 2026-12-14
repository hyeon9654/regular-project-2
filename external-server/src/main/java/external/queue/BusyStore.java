package external.queue;

import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;

// "이 회원의 이 일은 처리 중" 쪽지 (Redis). 쪽지가 있으면 같은 일을 또 못 맡김 (BusyStore = 처리 중 쪽지 보관)
@Component
@RequiredArgsConstructor
public class BusyStore {

    private static final String BUSY_KEY = "busy:";                    // 쪽지 이름 앞부분 (뒤에 일 종류:회원 번호)
    private static final Duration KEEP_TIME = Duration.ofDays(7);      // 7일 뒤 자동 삭제 (서버2 결과판 RESULT_KEEP과 같아야 함)

    private final StringRedisTemplate redis;

    // 쪽지가 없을 때만 요청번호를 적는다. 처음이면 true, 이미 있으면 false
    public boolean start(String type, Long memberId, String requestId) {
        Boolean first = redis.opsForValue().setIfAbsent(key(type, memberId), requestId, KEEP_TIME); // setIfAbsent: 없을 때만 적기 (SET ... NX EX)
        return Boolean.TRUE.equals(first);                             // 결과가 null일 수도 있어서 true인지만 봄
    }

    // 쪽지를 뗀다 (일이 끝났거나 실패했을 때)
    public void finish(String type, Long memberId) {
        redis.delete(key(type, memberId));                             // 쪽지 지우기 (DEL)
    }

    // 쪽지 이름 만들기 (예: busy:OPEN_ACCOUNT:6)
    private String key(String type, Long memberId) {
        return BUSY_KEY + type + ":" + memberId;
    }

    // 쪽지에 적힌 요청번호를 꺼낸다. 쪽지가 없으면 null (find = 찾기)
    public String find(String type, Long memberId) {
        return redis.opsForValue().get(key(type, memberId));          // 쪽지 읽기 (GET, 읽어도 안 지워짐)
    }
}