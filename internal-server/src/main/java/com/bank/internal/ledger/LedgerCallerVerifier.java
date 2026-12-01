package com.bank.internal.ledger;

import org.springframework.security.core.Authentication;

// 서버1의 서비스 신원과 전달된 회원의 신원을 모두 검증한 인증 객체에서 회원 ID를 꺼낸다.
// 서버 간 인증이 없거나 회원 컨텍스트가 검증되지 않았다면 null을 반환한다.
public interface LedgerCallerVerifier {
    Long findTrustedMemberId(Authentication authentication);
}
