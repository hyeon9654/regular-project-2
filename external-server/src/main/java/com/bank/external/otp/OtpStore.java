package com.bank.external.otp;

import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;

@Component
@RequiredArgsConstructor
public class OtpStore {
    private static final String WAIT_KEY = "otp:signup:wait:"; // 재발송 대기 키 앞부분
    private static final Duration WAIT_TIME = Duration.ofSeconds(30); // 30초
    private final StringRedisTemplate redis;

    // 대기키 만들기, 새로 만들었으면 true, 있으면 false
    public boolean startWait(String phone){
        Boolean made = redis.opsForValue()
                .setIfAbsent(WAIT_KEY + phone, "1", WAIT_TIME); // 키가 없을때만 만들고 30초 뒤 자동 삭제

        return Boolean.TRUE.equals(made); // true면 true, false나 null이면 false
    }
}
