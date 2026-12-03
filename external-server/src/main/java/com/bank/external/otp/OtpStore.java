package com.bank.external.otp;

import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Map;

@Component
@RequiredArgsConstructor
public class OtpStore {
    private static final String WAIT_KEY = "otp:signup:wait:";          // 재발송 대기 키 앞부분
    private static final Duration WAIT_TIME = Duration.ofSeconds(30);   // 30초
    private final StringRedisTemplate redis;
    private static final String CODE_KEY = "otp:signup:";               // 인증번호 키
    public static final Duration CODE_TIME = Duration.ofMinutes(3);     // 인증번호 유효시간 3분
    private static final String DONE_KEY = "otp:signup:done:";          // 인증 완료 키 앞부분
    private static final Duration DONE_TIME = Duration.ofMinutes(10);   // 인증 완료 유효시간 10분

    // 대기키 만들기, 새로 만들었으면 true, 있으면 false
    public boolean startWait(String phone){
        Boolean made = redis.opsForValue()
                .setIfAbsent(WAIT_KEY + phone, "1", WAIT_TIME); // 키가 없을때만 만들고 30초 뒤 자동 삭제

        return Boolean.TRUE.equals(made); // true면 true, false나 null이면 false
    }

    // 인증번호 해시와 틀린 횟수 저장, 3분 뒤 자동 삭제
    public void saveCode(String phone, String hash){
        String key = CODE_KEY + phone;          // key값
        redis.opsForHash().putAll(key, Map.of(  // opsForHash() -> 칸이 여러 개인 메모지
                "hash",hash,"fails","0"
        ));
        redis.expire(key, CODE_TIME); // 3분뒤 삭제
    }

    // 저장된 인증번호 해시 꺼내기, 없으면 null
    public String findCode(String phone){
        Object hash = redis.opsForHash().get(CODE_KEY + phone, "hash");
        return (String) hash;
    }

    // 틀린 횟수 확인
    public int getFails(String phone){
        Object fails = redis.opsForHash().get(CODE_KEY + phone, "fails");
        return fails == null ? 0 : Integer.parseInt((String) fails);
    }

    // 틀린 횟수 1늘리고, 늘어난 횟수 돌려주기
    public long addFail(String phone){
        // opsForHash().increment: 해시 칸의 숫자를 늘리고 새 값을 돌려줌
        return redis.opsForHash().increment(CODE_KEY+phone, "fails",1);
    }

    // 인증번호 지우기 (한 번 맞힌 번호는 다시 못 쓰게)
    public void deleteCode(String phone){
        // delete: 키를 통째로 지움
        redis.delete(CODE_KEY+phone);
    }

    // 인증 완료 표시 남기기, 10분 뒤 자동 삭제 (회원가입 API가 확인용)
    public void markDone(String phone){
        // opsForValue().set: 값 하나를 저장하고 만료 시간을 함께 정함
        redis.opsForValue().set(DONE_KEY+phone, "1", DONE_TIME);
    }

    // 인증 완료 표시가 있는지 확인 (회원가입 API가 맨 처음에 물어봄)
    public boolean isDone(String phone){
        Boolean has = redis.hasKey(DONE_KEY + phone);   // hasKey: 키가 Redis에 있으면 true
        return Boolean.TRUE.equals(has);                // null이 올 수도 있어서 TRUE일 때만 true
    }

    // 인증 완료 표시 지우기 (가입이 끝나면 같은 인증으로 또 가입 못 하게)
    public void deleteDone(String phone){
        redis.delete(DONE_KEY + phone);                 // 키를 통째로 지움
    }
}
