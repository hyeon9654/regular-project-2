package external.idcard;

import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Map;

// 얼굴 확인 결과 보관 (Redis, 시도 횟수와 통과 표시만, 얼굴 사진은 없음)
@Service
@RequiredArgsConstructor
class FaceStore {

    private static final String TRY_KEY = "face:try:";               // 시도 횟수 키 앞부분
    private static final Duration TRY_TIME = Duration.ofHours(1);    // 첫 시도부터 1시간 뒤 자동 삭제
    private static final String DONE_KEY = "face:done:";               // 얼굴 통과 표시 키 앞부분
    private static final Duration DONE_TIME = Duration.ofMinutes(10);  // 통과하고 10분 안에 계좌를 열어야 함

    private final StringRedisTemplate redis;

    // 시도 횟수 1 늘리고, 늘어난 횟수 돌려주기
    long addTry(Long memberId) {
        String key = TRY_KEY + memberId;
        redis.opsForValue().setIfAbsent(key, "0", TRY_TIME);   // 첫 시도면 0으로 만들고 1시간 시작, 있으면 그대로 둠
        return redis.opsForValue().increment(key);                   // increment: 숫자를 1 늘리고 새 값을 돌려줌 (남은 시간은 그대로)
    }

    // 얼굴 통과 표시 남기기 (어느 신분증 사진과 비교했는지, 몇 점이었는지)
    void markDone(Long memberId, String cardId, float score) {
        String key = DONE_KEY + memberId;
        redis.opsForHash().putAll(key, Map.of(
                "cardId", cardId,                                      // 비교한 신분증 사진 번호
                "score", String.valueOf(score)));                      // 닮은 점수를 글자로
        redis.expire(key, DONE_TIME);                                  // 10분 뒤 자동 삭제
    }

    // 이 신분증 사진으로 얼굴 확인을 통과했는지
    boolean isDone(Long memberId, String cardId) {
        Object doneId = redis.opsForHash().get(DONE_KEY + memberId, "cardId");  // 통과할 때 비교한 사진 번호 (없으면 null)
        return doneId != null && doneId.equals(cardId);                // 통과한 적이 있고, 지금 사진과 번호가 같으면 true
    }

    // 통과한 얼굴 점수 꺼내기 (없거나 10분 지났으면 null)
    Float findScore(Long memberId) {
        Object score = redis.opsForHash().get(DONE_KEY + memberId, "score");    // 점수 칸만 꺼내기
        if (score == null) {                                           // 통과한 적이 없으면
            return null;
        }
        return Float.valueOf((String) score);                          // 글자 → 숫자
    }

    // 통과 표시 지우기 (계좌 개설에 성공하면, 다음 계좌는 다시 확인하게)
    void deleteDone(Long memberId) {
        redis.delete(DONE_KEY + memberId);
    }
}