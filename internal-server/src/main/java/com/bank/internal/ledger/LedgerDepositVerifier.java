package com.bank.internal.ledger;

import java.math.BigDecimal;

// 권한 있는 승인 원본에서 참조번호, 회원, 계좌, 금액을 모두 대조한다.
// 검증을 통과하면 승인 원본의 원장 채널을 반환하고, 승인되지 않았으면 null을 반환한다.
public interface LedgerDepositVerifier {
    String findApprovedChannel(String depositReference, Long memberId, Long accountId, BigDecimal amount);
}
