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
    public boolean isTrustedServer(Authentication authentication) {
        if (!(authentication instanceof PreAuthenticatedAuthenticationToken) || !authentication.isAuthenticated()
                || !"external-server".equals(authentication.getName()) || !request.isUserInRole("SERVER")
                || request.getHeader("Authorization") != null
                || !(authentication.getCredentials() instanceof X509Certificate certificate)
                || !(request.getAttribute("jakarta.servlet.request.X509Certificate") instanceof X509Certificate[] chain)
                || chain.length == 0 || !certificate.equals(chain[0])) {
            return false;
        }
        return true;
    }

    @Override
    public Long findTrustedMemberId(Authentication authentication) {
        if (!isTrustedServer(authentication)) return null;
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
