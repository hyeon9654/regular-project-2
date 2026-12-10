package external.idcard;

import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDate;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

// 신분증 결과 보관 (Redis 10분, 읽은 값·통과 표시·뒷자리 가린 사진, 주민번호와 원본 사진은 없음)
@Component
@RequiredArgsConstructor
public class IdCardStore {

    private static final String READ_KEY = "idcard:read:";            // 읽은 값 키 앞부분
    private static final String DONE_KEY = "idcard:done:";            // 통과 표시 키 앞부분
    private static final Duration KEEP_TIME = Duration.ofMinutes(10); // 둘 다 10분 뒤 자동 삭제
    private static final String PHOTO_KEY = "idcard:photo:";          // 가린 사진 키 앞부분

    private final StringRedisTemplate redis;                          // StringRedisTemplate: 문자열로 Redis에 읽고 쓰기

    // 읽은 값 저장 (다시 찍으면 덮어씀)
    void saveRead(Long memberId, ReadCard card) {
        IdCardInfo info = card.info();
        Map<String, String> fields = new HashMap<>();                 // 해시 칸 (칸 이름 → 값)
        String key = READ_KEY + memberId;
        fields.put("cardId", card.cardId());                          // 추가: 사진 번호도 저장
        fields.put("idType", info.idType().name());                   // RESIDENT / DRIVER
        fields.put("name", info.name());
        fields.put("birthDate", info.birthDate().toString());         // 날짜는 "1995-01-01" 글자로
        if (info.issueDate() != null) {                               // 주민등록증은 발급일자 칸을 안 만듦
            fields.put("issueDate", info.issueDate().toString());
        }
        redis.delete(key);                                            // 예전 값 지우기 (면허증 → 주민등록증으로 다시 찍을 때 발급일 칸이 남지 않게)
        redis.opsForHash().putAll(key, fields);                       // 칸 여러 개 한 번에 저장
        redis.expire(key, KEEP_TIME);                                 // 10분 뒤 삭제
    }

    // 뒷자리를 가린 사진 저장 (다시 찍으면 덮어씀), 뒤로가서 또
    void savePhoto(Long memberId, ReadCard card, byte[] hiddenPhoto) {
        String key = PHOTO_KEY + memberId;
        String photoText = Base64.getEncoder().encodeToString(hiddenPhoto);      // Base64.getEncoder().encodeToString : 사진을 글자로 바꾸기
        redis.opsForHash().putAll(key, Map.of(
                "cardId", card.cardId(),                              // 사진 번호
                "idType", card.info().idType().name(),                // 신분증 종류를 글자로
                "photo", photoText));                                 // 가린 사진
        redis.expire(key, KEEP_TIME);                                            // 10분 뒤 자동 삭제
    }

    // 가린 사진 꺼내기 (없거나 10분 지났으면 null), cardId와 함께
    HiddenPhoto findPhoto(Long memberId) {
        Map<Object, Object> fields = redis.opsForHash().entries(PHOTO_KEY + memberId);
        if (fields.isEmpty()) {
            return null;
        }
        byte[] photo = Base64.getDecoder().decode((String) fields.get("photo"));   // Base64.getDecoder().decode: 글자를 다시 사진으로 (savePhoto의 반대)
        return new HiddenPhoto(
                (String) fields.get("cardId"),                        // 사진 번호
                IdType.valueOf((String) fields.get("idType")),        // 글자 → enum
                photo);                                               // 가린 사진
    }

    // 지금 보관된 사진의 번호만 꺼내기 (없으면 null)
    String findCardId(Long memberId) {
        return (String) redis.opsForHash().get(PHOTO_KEY + memberId, "cardId");   // 칸 하나만 꺼내기 (사진은 안 꺼냄)
    }

    // 읽은 값 꺼내기 (없거나 10분 지났으면 null)
    ReadCard findRead(Long memberId) {
        Map<Object, Object> fields = redis.opsForHash().entries(READ_KEY + memberId);  // 칸 전부 꺼내기 (없으면 빈 Map)
        if (fields.isEmpty()) {
            return null;
        }
        String cardId = (String) fields.get("cardId");                // 사진번호 꺼내기
        Object issueDate = fields.get("issueDate");                   // 주민등록증이면 null
        IdCardInfo info =  new IdCardInfo(
                IdType.valueOf((String) fields.get("idType")),        // 글자 → enum
                (String) fields.get("name"),
                LocalDate.parse((String) fields.get("birthDate")),    // 글자 → 날짜
                issueDate == null ? null : LocalDate.parse((String) issueDate));
        return new ReadCard(cardId, info);  // 사진 번호와 읽은 값을 묶어서 돌려주기
    }

    // 읽은 값 지우기 ("맞아요" 처리가 끝나면)
    void deleteRead(Long memberId) {
        redis.delete(READ_KEY + memberId);
    }

    // 통과 표시 남기기 (10분)
    void markDone(Long memberId, String cardId) {
        redis.opsForValue().set(DONE_KEY + memberId, cardId, KEEP_TIME);
        redis.expire(PHOTO_KEY + memberId, KEEP_TIME);                          // 사진도 지금부터 다시 10분 보관
    }

    // 통과 표시가 있는지 (계좌 개설이 맨 처음에 물어봄)
    public boolean isDone(Long memberId) {
        String doneId = redis.opsForValue().get(DONE_KEY + memberId);               // "맞아요"로 통과한 사진 번호 (없으면 null)
        Object photoId = redis.opsForHash().get(PHOTO_KEY + memberId, "cardId");    // 지금 보관된 사진 번호 (없으면 null)
        return doneId != null && doneId.equals(photoId);                            // 통과한 적이 있고, 두 번호가 같으면 true
    }

    // 신분증에 대해 보관한 것 모두 지우기 (계좌 개설에 성공하면, 다음 계좌는 다시 찍게)
    public void deleteAll(Long memberId) {
        redis.delete(List.of(                  // 여러 개를 한 번에 지우기
                READ_KEY + memberId,           // 읽은 값
                DONE_KEY + memberId,           // 통과 표시
                PHOTO_KEY + memberId));        // 가린 사진
    }
}