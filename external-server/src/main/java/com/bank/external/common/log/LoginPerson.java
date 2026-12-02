package com.bank.external.common.log;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

// 지금 요청 보낸 사람 (직원이면 employeeId, 고객이면 memberId, 로그인 전이면 둘 다 null)
public record LoginPerson(Long employeeId, Long memberId) {
    // 지금 로그인한 사람 찾기
    public static LoginPerson findNow() {
        // SecurityContextHolder: 지금 요청의 로그인 정보를 담아 둔 곳
        Authentication login = SecurityContextHolder.getContext().getAuthentication();

        if (!(login instanceof JwtAuthenticationToken jwtLogin)) { // 토큰 로그인이 없으면
            return new LoginPerson(null, null); // 아무것도 아님
        }

        Jwt jwt = jwtLogin.getToken(); // 토큰 꺼내기
        Long id = Long.valueOf(jwt.getSubject());
        String role = jwt.getClaimAsString("role");

        if ("STAFF".equals(role)) {
            return new LoginPerson(id, null);
        }
        if ("CUSTOMER".equals(role)) {
            return new LoginPerson(null, id);
        }
        return new LoginPerson(null, null); // 모르는 역할이면 아무도 아님
    }
}
