package com.bank.internal.member;

import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.ThreadLocalRandom;

@Component
public class MemberNoMaker {
    // 날짜를 "20261204" 형태로
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyyMMdd");

    // 회원 코드 만들기
    public String make(){
        String today = LocalDateTime.now().format(DAY);
        int number = ThreadLocalRandom.current().nextInt(10000); // 0~-9999

        // M-20261204-무작위숫자4자리
        return "M-"+today+"-"+String.format("%04d",number);
    }
}
