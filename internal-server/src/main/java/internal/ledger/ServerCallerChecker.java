package internal.ledger;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.authentication.preauth.PreAuthenticatedAuthenticationToken;
import org.springframework.stereotype.Component;

import java.security.cert.X509Certificate;
import java.util.Enumeration;

@Component
@RequiredArgsConstructor
class ServerCallerChecker implements LedgerCallerVerifier {
    private final HttpServletRequest request;

    @Override
    public Long findTrustedMemberId(Authentication authentication) {
        // 팀 X.509 필터가 허용한 서버1의 인증서가 현재 TLS 요청에도 있어야 한다.
        if (!(authentication instanceof PreAuthenticatedAuthenticationToken) || !authentication.isAuthenticated()
                || !"external-server".equals(authentication.getName()) || !request.isUserInRole("SERVER")
                || request.getHeader("Authorization") != null
                || !(authentication.getCredentials() instanceof X509Certificate certificate)
                || !(request.getAttribute("jakarta.servlet.request.X509Certificate") instanceof X509Certificate[] chain)
                || chain.length == 0 || !certificate.equals(chain[0])) {
            return null;
        }

        // 첫 값만 읽으면 중복 헤더를 구분할 수 없다. 쉼표로 합쳐진 값도 숫자 검증에서 거절한다.
        Enumeration<String> members = request.getHeaders("X-Fink-Member");
        if (members == null || !members.hasMoreElements()) return null;
        String member = members.nextElement();
        if (members.hasMoreElements() || !member.matches("[0-9]{1,19}")) return null;
        try {
            long memberId = Long.parseLong(member);
            return memberId > 0 ? memberId : null;
        } catch (NumberFormatException overflow) {
            return null;
        }
    }
}
