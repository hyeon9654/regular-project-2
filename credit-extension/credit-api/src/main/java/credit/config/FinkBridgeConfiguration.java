package credit.config;

import credit.identity.*;
import java.time.Clock;
import java.util.Arrays;
import org.springframework.context.annotation.*;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;

/** Staged internal identity adapter only. Existing demo financial routes remain absent. */
@Configuration(proxyBeanMethods=false) @Profile("fink-bridge")
public class FinkBridgeConfiguration {
    private final Environment env;
    public FinkBridgeConfiguration(Environment env){this.env=env;validate(env);}
    public static void validate(Environment env){
        if(!Arrays.equals(env.getActiveProfiles(),new String[]{"fink-bridge"}) ||
            !"true".equals(env.getProperty("credit.bridge.enabled")) ||
            !"true".equals(env.getProperty("server.ssl.enabled")) ||
            !"need".equalsIgnoreCase(env.getProperty("server.ssl.client-auth","")) ||
            env.getProperty("server.ssl.bundle","").isBlank() ||
            !"none".equalsIgnoreCase(env.getProperty("server.forward-headers-strategy","none")) ||
            !"true".equals(env.getProperty("credit.infrastructure-enabled")) ||
            !"true".equals(env.getProperty("credit.database-enabled")))
            throw new IllegalStateException("Dedicated authenticated Fink bridge configuration required");
    }
    @Bean FinkIdentityRepository finkIdentityRepository(JdbcTemplate jdbc){return new FinkIdentityRepository(jdbc);}
    @Bean FinkIdentityAccess finkIdentityAccess(FinkIdentityRepository repository,Clock clock){return new FinkIdentityAccess(repository,clock);}
    @Bean org.springframework.security.core.userdetails.UserDetailsService noBridgeTestUsers(){
        return new org.springframework.security.provisioning.InMemoryUserDetailsManager();
    }
    @Bean SecurityFilterChain bridgeSecurity(HttpSecurity http,Clock clock)throws Exception{
        // Only direct service mTLS requests: browsers/cookies must terminate at server1 with its CSRF policy.
        http.sessionManagement(s->s.sessionCreationPolicy(SessionCreationPolicy.STATELESS)).formLogin(f->f.disable()).httpBasic(b->b.disable())
            .csrf(c->c.ignoringRequestMatchers("/internal/fink/identity","/internal/fink/credit/**"))
            .addFilterBefore(new FinkBridgeFilter(clock,"true".equals(env.getProperty("credit.bridge.approval-enabled","false"))),AuthorizationFilter.class)
            .authorizeHttpRequests(a->a.requestMatchers(org.springframework.http.HttpMethod.POST,"/internal/fink/identity").hasAnyAuthority("CREDIT_CUSTOMER","CREDIT_STAFF")
                .requestMatchers("/internal/fink/credit/customer/**").hasAuthority("CREDIT_CUSTOMER")
                .requestMatchers("/internal/fink/credit/staff/**").hasAuthority("CREDIT_STAFF").anyRequest().denyAll())
            .exceptionHandling(e->e.authenticationEntryPoint((r,s,c)->{s.setStatus(401);s.setContentType("application/json;charset=UTF-8");s.getWriter().write("{\"code\":\"UNAUTHORIZED\",\"message\":\"Authentication required\"}");})
                .accessDeniedHandler((r,s,c)->{s.setStatus(403);s.setContentType("application/json;charset=UTF-8");s.getWriter().write("{\"code\":\"FORBIDDEN\",\"message\":\"Access denied\"}");}));
        return http.build();
    }
}
