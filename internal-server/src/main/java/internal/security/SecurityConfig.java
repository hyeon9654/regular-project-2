package internal.security;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;

// 서버2는 HTTP 주소가 하나도 없다. 서버1의 요청은 모두 Redis 스트림 큐(stream:ledger)로만 들어온다.
@Configuration
public class SecurityConfig {
    @Bean // 로그인할 수 있는 사람 명단 (비워 둠)
    public UserDetailsService nobody() {
        // 📦 스프링 제공 InMemoryUserDetailsManager: 메모리에 둔 명단에서 사용자를 찾는다
        // 명단이 비어 있으면 아무도 로그인 못 하고, 스프링이 임시 비밀번호를 만들어 로그에 찍지도 않는다
        return new InMemoryUserDetailsManager();
    }

    @Bean // 서버2로 들어오는 HTTP 요청을 검사하는 규칙
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        http
                // 브라우저 쿠키로 로그인하는 곳이 아니라서 CSRF 검사는 끈다
                .csrf(csrf -> csrf.disable())
                // 로그인이 없으니 세션(JSESSIONID)도 만들지 않는다
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                // HTTP로 오는 요청은 주소와 상관없이 모두 막는다 (403)
                .authorizeHttpRequests(auth -> auth.anyRequest().denyAll());
        // 위 규칙으로 필터 묶음을 완성한다
        return http.build();
    }
}
