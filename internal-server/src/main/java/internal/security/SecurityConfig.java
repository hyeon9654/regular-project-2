package internal.security;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.web.authentication.preauth.x509.SubjectX500PrincipalExtractor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;

import java.security.cert.X509Certificate;

// 비밀번호를 Redis에 보관하지 않도록 내부 이체 실행만 별도의 mTLS 경로를 사용한다.
@Configuration
public class SecurityConfig {
    public static final String TRANSFER_PATH = "/internal/ledger/transfers";
    private final SubjectX500PrincipalExtractor principal = new SubjectX500PrincipalExtractor();
    @Bean // 로그인할 수 있는 사람 명단 (비워 둠)
    public UserDetailsService nobody() {
        // 📦 스프링 제공 InMemoryUserDetailsManager: 메모리에 둔 명단에서 사용자를 찾는다
        // 명단이 비어 있으면 아무도 로그인 못 하고, 스프링이 임시 비밀번호를 만들어 로그에 찍지도 않는다
        return new InMemoryUserDetailsManager();
    }

    @Bean // 서버2로 들어오는 HTTP 요청을 검사하는 규칙
    public SecurityFilterChain filterChain(HttpSecurity http,
            @Value("${fink.ledger.transfer-mtls.enabled:false}") boolean transferEnabled,
            @Value("${fink.ledger.credit.enabled:false}") boolean creditEnabled) throws Exception {
        http
                // 브라우저 쿠키로 로그인하는 곳이 아니라서 CSRF 검사는 끈다
                .csrf(csrf -> csrf.disable())
                // 로그인이 없으니 세션(JSESSIONID)도 만들지 않는다
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.POST, TRANSFER_PATH).access((authentication, context) ->
                                new AuthorizationDecision(transferEnabled && fromServerOne(context.getRequest())))
                        .requestMatchers(HttpMethod.POST,"/internal/ledger/credit/execute","/internal/ledger/credit/authorizations","/internal/ledger/credit/lookup","/internal/ledger/credit/mandates","/internal/ledger/credit/mandates/revoke").access((authentication,context) ->
                                new AuthorizationDecision(creditEnabled && fromServerOne(context.getRequest())))
                        .requestMatchers(HttpMethod.GET,"/internal/ledger/credit/accounts/{member}/{account}/state").access((authentication,context) ->
                                new AuthorizationDecision(creditEnabled && fromServerOne(context.getRequest())))
                        .anyRequest().denyAll());
        // 위 규칙으로 필터 묶음을 완성한다
        return http.build();
    }

    private boolean fromServerOne(HttpServletRequest request) {
        if (!request.isSecure() || !(request.getAttribute("jakarta.servlet.request.X509Certificate")
                instanceof X509Certificate[] chain) || chain.length == 0) return false;
        try {
            return "external-server".equals(principal.extractPrincipal(chain[0]));
        } catch (BadCredentialsException error) {
            return false;
        }
    }
}
