package com.bank.internal.account.dto;

public record AccountOpenResponse(
        Long accountId,                           // 계좌 ID
        String accountNo                          // 계좌번호
) {
}