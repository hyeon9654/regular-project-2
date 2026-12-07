package com.bank.external.idcard.dto;

import com.bank.external.idcard.IdCardInfo;

import java.time.LocalDate;

// 신분증 읽기 응답 (서버1 → 앱)
public record IdCardReadResponse(
        String name,                                                   // 이름
        LocalDate birthDate,                                           // 생년월일
        LocalDate issueDate                                            // 발급일자 (주민등록증이면 null)
) {
    // 읽은 값에서 화면에 보여 줄 것만 골라 응답으로
    public static IdCardReadResponse from(IdCardInfo info) {
        return new IdCardReadResponse(info.name(), info.birthDate(), info.issueDate());
    }
}