package external.security;

import external.common.log.RequestLogFilter;
import jakarta.servlet.http.Cookie;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationProvider;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.oauth2.server.resource.web.BearerTokenResolver;
import org.springframework.security.oauth2.server.resource.web.DefaultBearerTokenResolver;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.authentication.AuthenticationEntryPointFailureHandler;
import org.springframework.security.web.context.SecurityContextHolderFilter;

@Configuration
public class SecurityConfig {

    // This chain accepts only the dedicated service certificate, never browser JWT/cookies/headers.
    @Bean
    @org.springframework.core.annotation.Order(0)
    public SecurityFilterChain creditPlatformSecurity(HttpSecurity http, org.springframework.core.env.Environment env, SecurityErrorHandler securityErrorHandler) throws Exception {
        http.securityMatcher("/internal/credit-platform/**")
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .csrf(c -> c.disable()).formLogin(f -> f.disable()).httpBasic(b -> b.disable())
            .x509(x -> x.subjectPrincipalRegex("CN=(.*?)(?:,|$)").userDetailsService(name -> {
                if (!"need".equalsIgnoreCase(env.getProperty("server.ssl.client-auth", "")) ||
                    env.getProperty("server.ssl.bundle", "").isBlank() || !"fink-credit".equals(name))
                    throw new org.springframework.security.core.userdetails.UsernameNotFoundException("Untrusted credit service");
                return org.springframework.security.core.userdetails.User.withUsername(name).password("").roles("CREDIT_PLATFORM").build();
            }))
            .addFilterBefore(new org.springframework.web.filter.OncePerRequestFilter(){
                @Override protected void doFilterInternal(jakarta.servlet.http.HttpServletRequest request,jakarta.servlet.http.HttpServletResponse response,jakarta.servlet.FilterChain chain) throws java.io.IOException,jakarta.servlet.ServletException {
                    if(!request.isSecure()){securityErrorHandler.commence(request,response,new org.springframework.security.authentication.InsufficientAuthenticationException("Direct TLS required"));return;}
                    chain.doFilter(request,response);
                }
            },org.springframework.security.web.authentication.preauth.x509.X509AuthenticationFilter.class)
            .authorizeHttpRequests(a -> a
                .requestMatchers(org.springframework.http.HttpMethod.GET,"/internal/credit-platform/customers/{member}").hasRole("CREDIT_PLATFORM")
                .requestMatchers(org.springframework.http.HttpMethod.POST,"/internal/credit-platform/agreements/sms","/internal/credit-platform/funding/execute","/internal/credit-platform/funding/lookup").hasRole("CREDIT_PLATFORM")
                .anyRequest().denyAll())
            .exceptionHandling(e -> e.authenticationEntryPoint(securityErrorHandler)
                .accessDeniedHandler(securityErrorHandler))
            // 여신 서비스가 부른 내부 요청도 같은 추적번호로 로그에 남긴다 ( 인증·권한 규칙은 위 그대로 )
            .addFilterAfter(new RequestLogFilter(), SecurityContextHolderFilter.class);
        return http.build();
    }

    // 경비원 규칙표 (요청이 컨트롤러에 가기전에 거치는 검사 줄)
    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http, JwtDecoder jwtDecoder,
                                                   SecurityErrorHandler securityErrorHandler) throws Exception{
        http
                // CSRF 방어 켜기 (직원 웹 REACT용)
                // 단, Authorization 헤더로 토큰이 온 요청(고객 앱)은 쿠키를 안 쓰니까 검사에서 뺀다
                .csrf(csrf -> csrf.spa()
                        .ignoringRequestMatchers(request -> request.getHeader(HttpHeaders.AUTHORIZATION) != null)
                        // 고객 로그인 (토큰 받기 전이라 헤더가 없음, 쿠키도 안 씀) 추가
                        .ignoringRequestMatchers("/api/auth/customer/**"))


                // 서버가 로그인 상태를 세션에 기억하지 않기
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))

                // 스프링 기본으로 띄우는 로그인 화면 끄기
                .formLogin(form -> form.disable())

                // 브라우저 팝업 로그인 끄기
                .httpBasic(basic -> basic.disable())

                // 문 규칙
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/api/auth/**", "/csrf", "/error").permitAll() // 로그인, CSRF 쪽지, 에러 응답은 누구나
                        .requestMatchers("/api/customer/**").hasRole("CUSTOMER")            // 고객문
                        .requestMatchers("/api/staff/**").hasRole("STAFF")                  // 직원문
                        .anyRequest().denyAll())                                              // 위에 없는 주소는 전부 거절

                // 401, 403을 {code, message} JSON으로 응답
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint(securityErrorHandler) // 401 : 토큰 없음
                        .accessDeniedHandler(securityErrorHandler))     // 403 : 권한 없음

                // 경비원(토큰 검사 필터)을 문 규칙 검사(AuthorizationFilter)보다 앞에 세운다
                // 토큰으로 "누구 + 권한"을 먼저 알아낸 다음에 문 규칙이 hasRole 로 확인할 수 있게
                .addFilterBefore(jwtFilter(jwtDecoder, securityErrorHandler), AuthorizationFilter.class)

                // SecurityContextHolderFilter: 요청 동안 로그인 정보를 보관했다가 끝나면 비우는 필터
                // 요청 로그 필터를 로그인 정보 보관함(SecurityContextHolderFilter) 바로 뒤에 세운다
                // -> 401·403으로 막힌 요청도 기록되고, 끝날 때 "누가"도 읽을 수 있다
                .addFilterAfter(new RequestLogFilter(), SecurityContextHolderFilter.class);

        return http.build();
    }

    // 비밀번호(간편비밀번호 포함)를 BCrypt로 갈아서 저장, 비교하는 기계
    @Bean
    public PasswordEncoder passwordEncoder(){
        return new BCryptPasswordEncoder();
    }

    // 토큰의 role 칸 -> ROLE_CUSTOMER / ROLE_STAFF 권한으로 바꾸는 변환기 , hasRole() 메소드는 ROLE_XXX을 찾는다
    // ** 스프링은 기본으로 토큰의 scope 칸만 읽어서 권한을 만드는데,우리는 토큰의 role 칸을 읽어서 ROLE_XXX 권한을 만들게 바꾼다
    private JwtAuthenticationConverter roleConvertor(){
        JwtGrantedAuthoritiesConverter authorities = new JwtGrantedAuthoritiesConverter();
        authorities.setAuthoritiesClaimName("role");    // 권한은 토큰의 "role"칸을 읽어
        authorities.setAuthorityPrefix("ROLE_");        // 앞에 ROLE_을 붙힌다 ex) ROLE_CUSTOMER

        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(authorities); // 권한 만드는 규칙을 위에 만든 것으로 끼워 넣기

        return converter;
    }

    // 토큰 꺼내는 곳 : Authorization 헤더(고객 앱) -> 없으면 accessToken 쿠키 (직원 웹)
    private BearerTokenResolver tokenResolver(){
        DefaultBearerTokenResolver headerResolver = new DefaultBearerTokenResolver();

        return request -> { // request 는 지금 넣는 게 아니라, 요청이 올 때마다 경비원이 넣어서 부른다
            // 1. 열린 문에서는 토큰을 안본다
            String uri = request.getRequestURI();
            if(uri.startsWith("/api/auth/") || uri.equals("/csrf") || uri.equals("/error")){
                return null;
            }

            // 2. 헤더에 있으면 그걸 쓴다 (고객 앱)
            String fromHeader = headerResolver.resolve(request);
            if (fromHeader != null){
                return fromHeader;
            }

            // 3. 없으면 쿠키에서 accessToken을 찾는다 (직원 웹)
            Cookie[] cookies = request.getCookies();
            if (cookies == null){
                return null;
            }
            for (Cookie cookie : cookies) {
                if ("accessToken".equals(cookie.getName())){
                    return cookie.getValue();
                }
            }
            return null; // 토큰 없음
        };
    }

    // 토큰 검사 필터(경비원) 조립 -> 지금까지 만든 부품을 하나로 합치기
    private BearerTokenAuthenticationFilter jwtFilter(JwtDecoder jwtDecoder, SecurityErrorHandler securityErrorHandler){
        // 1. 담당자 : 디코더로 도장 확인 + 변환기로 role -> ROLE_ 권한 만들기
        JwtAuthenticationProvider provider = new JwtAuthenticationProvider(jwtDecoder);
        provider.setJwtAuthenticationConverter(roleConvertor());

        // 2. 토큰 꺼내는 창구 : 토큰 찾는 부품을 끼우기
        BearerTokenAuthenticationConverter tokenConverter = new BearerTokenAuthenticationConverter();
        tokenConverter.setBearerTokenResolver(tokenResolver()); // 토큰은 헤더 -> 쿠키 순으로 찾기

        // 3. 경비원 완성 : 창구(ProviderManager)에 담당자 앉히고, 토큰 꺼내는 창구를 연결
        BearerTokenAuthenticationFilter filter = new BearerTokenAuthenticationFilter(new ProviderManager(provider), tokenConverter);
        filter.setAuthenticationFailureHandler(
                new AuthenticationEntryPointFailureHandler(securityErrorHandler));  // 토큰이 잘못됐을 때도 {code, message}
        return filter;
    }
}
