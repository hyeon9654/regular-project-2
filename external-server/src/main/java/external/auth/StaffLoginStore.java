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
}