package com.bank.external.otp;

import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Map;

@Component
@RequiredArgsConstructor
public class OtpStore {
    private static final String WAIT_KEY = "otp:signup:wait:"; // 재발송 대기 키 앞부분
    private static final Duration WAIT_TIME = Duration.ofSeconds(30); // 30초
    private final StringRedisTemplate redis;
    private static final String CODE_KEY = "otp:signup:";              // 인증번호 키
    public static final Duration CODE_TIME = Duration.ofMinutes(3);  // 인증번호 유효시간 3분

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
}
