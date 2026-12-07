package com.bank.external.idcard.dto;

import com.bank.external.idcard.IdCardInfo;

import java.time.LocalDate;

// 같은 사람인지 묻는 요청 (서버1 → 서버2)
public record SamePersonRequest(
        String name,                                                   // 신분증 이름
        LocalDate birthDate                                            // 신분증 생년월일
) {
    // 읽은 값에서 비교할 두 칸만 골라 요청으로 (발급일자·종류는 안 보냄)
    public static SamePersonRequest from(IdCardInfo info) {
        return new SamePersonRequest(info.name(), info.birthDate());
    }
}