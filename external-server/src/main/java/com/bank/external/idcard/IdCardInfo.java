package com.bank.external.idcard;

import java.time.LocalDate;

// 신분증에서 읽은 값 (Redis에 10분 보관, 주민번호는 없음)
public record IdCardInfo(
        IdType idType,                                                 // 신분증 종류
        String name,                                                   // 이름
        LocalDate birthDate,                                           // 생년월일 (주민번호 앞자리로 만든 날짜)
        LocalDate issueDate                                            // 발급일자 (운전면허증만, 주민등록증은 null)
) {
}