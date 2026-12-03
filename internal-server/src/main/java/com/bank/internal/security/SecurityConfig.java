package com.bank.internal.security;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
public class SecurityConfig {
    @Bean // 인증서 CN으로 "어느 서버인지" 찾을때 쓰는 명단
    public UserDetailsService serverList(){
        UserDetails server1 = User.withUsername("external-server")  // 서버1 인증서의 CN과 같은 이름
                .password("")       // 비밀번호는 인증서가 대신
                .roles("SERVER")
                .build();

        // InMemoryUserDetailsManager : 메모리에 둔 명단에서 이름으로 사용자 찾아준다
        return new InMemoryUserDetailsManager(server1);
    }

    @Bean // 서버2로 들어오는 모든 요청을 검사하는 규칙
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        http
                // 브라우저 쿠키로 로그인하는 곳이 아니라서 CSRF 검사는 끈다
                .csrf(csrf -> csrf.disable())

                // 요청마다 인증서로 확인하므로 세션(JSESSIONID)을 만들지 않는다
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))

                // 📦 스프링 제공 X.509 필터: 인증서에서 CN을 꺼내 serverList에서 찾고, 있으면 로그인시킨다
                .x509(Customizer.withDefaults())
                .authorizeHttpRequests(auth -> auth
                        // 원장 API는 ROLE_SERVER(서버1)만 통과
                        .requestMatchers("/internal/**").hasRole("SERVER")
                        // 그 밖의 주소는 누구든 막는다
                        .anyRequest().denyAll());
        // 위 규칙으로 필터 묶음을 완성한다
        return http.build();
    }
}
