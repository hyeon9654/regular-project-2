package internal.ledger;

import org.springframework.security.core.Authentication;

// 서버1의 서비스 신원과 전달된 회원의 신원을 모두 검증한 인증 객체에서 회원 ID를 꺼낸다.
// 서버 간 인증이 없거나 회원 컨텍스트가 검증되지 않았다면 null을 반환한다.
public interface LedgerCallerVerifier {
    // 회원 ID를 신뢰할 근거가 없는 호출은 원장 서비스까지 진행시키지 않는다.
    Long findTrustedMemberId(Authentication authentication);

    default boolean isTrustedServer(Authentication authentication) { return false; }
}
