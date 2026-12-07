package com.bank.external.account.dto;

// 계좌 개설 응답 (서버1 → 앱)
public record AccountOpenResponse(
        String accountNo,                         // 계좌번호 (M18 화면에 표시)
        long balance                              // 잔액 (새 계좌라 0)
) {
}