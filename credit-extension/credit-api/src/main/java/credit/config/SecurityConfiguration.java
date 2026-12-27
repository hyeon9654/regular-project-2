package credit.config;

import credit.common.exception.ErrorResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import tools.jackson.databind.json.JsonMapper;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;

@Configuration(proxyBeanMethods = false)
@org.springframework.context.annotation.Profile("!local-demo & !fink-bridge")
public class SecurityConfiguration {
    @Bean UserDetailsService noDevelopmentUsers() { return new InMemoryUserDetailsManager(); }

    @Bean
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
    SecurityFilterChain creditSecurity(HttpSecurity http, JsonMapper json) throws Exception {
        http.sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .formLogin(f -> f.disable()).httpBasic(b -> b.disable())
                .authorizeHttpRequests(a -> a.requestMatchers(HttpMethod.GET, "/health", "/health/ready").permitAll()
                        .anyRequest().denyAll())
                .exceptionHandling(e -> e.authenticationEntryPoint((request, response, cause) -> {
                    response.setStatus(401); response.setContentType("application/json;charset=UTF-8");
                    response.getWriter().write(json.writeValueAsString(new ErrorResponse("UNAUTHORIZED", "인증이 필요합니다.")));
                }).accessDeniedHandler((request, response, cause) -> {
                    response.setStatus(403); response.setContentType("application/json;charset=UTF-8");
                    response.getWriter().write(json.writeValueAsString(new ErrorResponse("FORBIDDEN", "접근이 허용되지 않습니다.")));
                }));
        return http.build();
    }
}
