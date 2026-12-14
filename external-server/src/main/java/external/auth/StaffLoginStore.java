package external.auth;

import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;

@Component
@RequiredArgsConstructor
public class StaffLoginStore {
    private final StringRedisTemplate redis;

    private static final String FAIL_KEY = "staff:fail:";                 // 비번 틀린 횟수 키 앞부분
    private static final String LOCK_KEY = "staff:lock:";                 // 잠금 표시 키 앞부분
    private static final String PASS_KEY = "staff:pass:";                 // 비번 통과 표시 키 앞부분
    private static final Duration PASS_TIME = Duration.ofMinutes(5);      // 통과 표시 유지 시간 5분
    private static final Duration LOCK_TIME = Duration.ofMinutes(30);     // 잠금·실패 기록 유지 시간 30분

    // 잠겨 있는지 확인
    public boolean isLocked(String employeeNo) {
        Boolean has = redis.hasKey(LOCK_KEY + employeeNo);                // 잠금 표시 키가 있으면 true
        return Boolean.TRUE.equals(has);                                  // null이 올 수도 있어서 TRUE일 때만 true
    }

    // 틀린 횟수 1 늘리고, 늘어난 횟수 돌려주기
    public long addFail(String employeeNo) {
        String key = FAIL_KEY + employeeNo;                               // 이 사번의 실패 키
        Long count = redis.opsForValue().increment(key);                  // 숫자 1 늘리기 (키가 없으면 1부터)
        redis.expire(key, LOCK_TIME);                                     // 마지막으로 틀린 때부터 30분 뒤 자동 삭제
        return count == null ? 0 : count;                                 // 늘어난 횟수
    }

    // 30분 잠그기 (실패 횟수는 지움)
    public void lock(String employeeNo) {
        redis.opsForValue().set(LOCK_KEY + employeeNo, "1", LOCK_TIME);   // 잠금 표시 남기기, 30분 뒤 자동으로 풀림
        redis.delete(FAIL_KEY + employeeNo);                              // 풀린 뒤엔 다시 0번부터
    }

    // 비번이 맞으면 틀린 횟수 지우기
    public void clearFail(String employeeNo) {
        redis.delete(FAIL_KEY + employeeNo);                              // 키를 통째로 지움
    }

    // 비번 통과 표시 남기기 (값은 직원 번호), 5분 뒤 자동 삭제
    public void markPass(String employeeNo, Long employeeId) {
        redis.opsForValue().set(PASS_KEY + employeeNo, String.valueOf(employeeId), PASS_TIME);   // Redis엔 글자로만 저장해서 숫자를 글자로 바꿈
    }

    // 비번 통과한 직원 번호 꺼내기, 표시가 없으면(안 했거나 5분 지남) null
    public Long findPass(String employeeNo) {
        String id = redis.opsForValue().get(PASS_KEY + employeeNo);       // 저장된 직원 번호 글자
        return id == null ? null : Long.valueOf(id);                      // 있으면 숫자로 바꿔 돌려줌
    }

    // 통과 표시 지우기 (로그인이 끝나면 같은 표시로 또 못 들어오게)
    public void deletePass(String employeeNo) {
        redis.delete(PASS_KEY + employeeNo);                              // 키를 통째로 지움
    }
}