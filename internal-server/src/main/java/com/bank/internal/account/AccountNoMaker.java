package com.bank.internal.account;

import org.springframework.stereotype.Component;

import java.util.concurrent.ThreadLocalRandom;

@Component
class AccountNoMaker {

    // 계좌번호 만들기 (예 110-234-567890)
    String make() {
        int middle = ThreadLocalRandom.current().nextInt(1000);      // 가운데 3자리 (0~999)
        int last = ThreadLocalRandom.current().nextInt(1000000);     // 끝 6자리 (0~999999)
        return "110-" + String.format("%03d", middle)                // 앞 3자리가 모자라면 0으로 채움
                + "-" + String.format("%06d", last);                 // 6자리가 모자라면 0으로 채움
    }
}
