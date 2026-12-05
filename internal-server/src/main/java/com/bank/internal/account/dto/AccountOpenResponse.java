package com.bank.internal.account.dto;

// 계좌 개설 응답 (서버2 → 서버1)
public record AccountOpenResponse(
        Long accountId,                           // 계좌 ID
        String accountNo,                         // 계좌번호
        boolean created                           // 새로 만들었으면 true, 이미 있던 계좌면 false
) {
}