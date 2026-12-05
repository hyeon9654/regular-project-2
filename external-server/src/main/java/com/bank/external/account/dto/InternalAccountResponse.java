package com.bank.external.account.dto;

// 서버2가 돌려준 계좌 개설 응답
public record InternalAccountResponse(
        Long accountId,                           // 계좌 ID (사본 동기화 때 씀)
        String accountNo                          // 계좌번호
) {
}