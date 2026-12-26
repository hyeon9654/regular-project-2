package credit.config;

import credit.workflow.*;
import credit.contract.domain.EligibilityObservation;
import credit.drawdown.service.*;
import credit.repayment.service.PrincipalRepaymentPolicy;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.*;
import org.springframework.context.annotation.*;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import tools.jackson.databind.json.JsonMapper;
import credit.common.exception.ErrorResponse;

/** Test authentication is explicitly opt-in, loopback-bound, isolated DB only. No production JWT adapter. */
@Configuration(proxyBeanMethods=false)
@Profile("local-demo")
public class LocalDemoConfiguration {
    private final Environment env;
    public LocalDemoConfiguration(Environment env) {
        this.env=env;
        assertSafe(env);
    }
    public static void assertSafe(Environment env) {
        if(!"true".equals(env.getProperty("CREDIT_LOCAL_DEMO_ENABLED")) ||
            !"127.0.0.1".equals(env.getProperty("server.address")) ||
            !"true".equals(env.getProperty("credit.infrastructure-enabled")) ||
            !"true".equals(env.getProperty("credit.database-enabled")) ||
            !"false".equals(env.getProperty("credit.redis-enabled")) ||
            !Arrays.equals(env.getActiveProfiles(),new String[]{"local-demo"}))
            throw new IllegalStateException("Dedicated loopback local-demo configuration required");
    }
    @Bean DemoActors demoActors() {
        Map<String,UUID> ids=new HashMap<>();
        for(String name:List.of("customer","other","staff")) ids.put(name,UUID.fromString(required("CREDIT_DEMO_"+name.toUpperCase(Locale.ROOT)+"_ID")));
        if(new HashSet<>(ids.values()).size()!=3) throw new IllegalArgumentException("Distinct demo identities required");
        return new DemoActors(ids);
    }
    @Bean UserDetailsService demoUsers(JdbcTemplate jdbc) {
        Boolean identity=jdbc.queryForObject("SELECT current_database()='fink_credit_dev' AND current_user='fink_credit_app' "
            +"AND host(inet_server_addr())='127.0.0.1' AND inet_server_port()=15432 AND EXISTS "
            +"(SELECT 1 FROM credit_guard.environment_marker WHERE singleton AND project_code='credit-extension-dev-v1')",Boolean.class);
        if(!Boolean.TRUE.equals(identity)) throw new IllegalStateException("Demo database identity rejected");
        var encoder=new BCryptPasswordEncoder(10);
        var users=new InMemoryUserDetailsManager();
        for(String name:List.of("customer","other","staff")) {
            String stem="CREDIT_DEMO_"+name.toUpperCase(Locale.ROOT);
            String password=required(stem+"_PASSWORD");
            if(password.length()<24) throw new IllegalArgumentException("Strong demo credentials required");
            UUID id=UUID.fromString(required(stem+"_ID")); boolean staff=name.equals("staff");
            Integer count=jdbc.queryForObject("SELECT count(*) FROM credit.demo_principal WHERE principal_id=? AND role=? AND can_approve=?",
                Integer.class,id,staff?"STAFF":"CUSTOMER",staff);
            if(count==null || count!=1) throw new IllegalArgumentException("Demo fixture identity mismatch");
            users.createUser(User.withUsername(name).password("{bcrypt}"+encoder.encode(password)).authorities(staff?"CREDIT_APPROVER":"CREDIT_CUSTOMER").build());
        }
        String worker=env.getProperty("CREDIT_ANALYSIS_WORKER_PASSWORD","");
        if(worker.length()>=32)users.createUser(User.withUsername("analysis-worker").password("{bcrypt}"+encoder.encode(worker)).authorities("CREDIT_ANALYSIS_WORKER").build());
        return users;
    }
    @Bean TrustedActorProvider localActor(DemoActors actors) { return ()->actors.require("CREDIT_CUSTOMER"); }
    @Bean EligibilityProvider localObservation(JdbcTemplate jdbc) {
        return (member,contract)->jdbc.query("SELECT * FROM credit.drawdown_eligibility WHERE member_id=? AND source_kind='TEST_FIXTURE'",(rs,i)->
            new EligibilityObservation(member,EligibilityObservation.State.valueOf(rs.getString("fds")),
                EligibilityObservation.State.valueOf(rs.getString("delinquency")),rs.getBoolean("confirmed")?
                EligibilityObservation.Verification.CURRENT_FOR_THIS_EVALUATION:EligibilityObservation.Verification.UNKNOWN,
                rs.getTimestamp("observed_at").toInstant(),EligibilityObservation.State.valueOf(rs.getString("frozen")),
                EligibilityObservation.State.valueOf(rs.getString("explanation"))),member).stream().findFirst().orElse(null);
    }
    @Bean PrincipalRepaymentPolicy localRepaymentClearance(JdbcTemplate jdbc) {
        return contract->Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM credit.repayment_clearance WHERE contract_id=? "
            +"AND priority_debt_state='NONE' AND funding_state='CLEAR' AND source_kind='TEST_FIXTURE')",Boolean.class,contract));
    }
    @Bean WorkflowStore workflowStore(JdbcTemplate jdbc) { return new WorkflowStore(jdbc); }
    @Bean AnalysisService analysisService(WorkflowStore s,WorkflowService w,JsonMapper json,java.time.Clock clock) { return new AnalysisService(s,w,json,clock,env); }
    @Bean FinanceService financeService(WorkflowService w,WorkflowStore s,credit.interest.DailyInterestService daily,java.time.Clock clock,AgreementService agreements,SmsSender sender) { return new FinanceService(w,s,daily,clock,agreements,sender); }
    @Bean WorkflowService workflow(WorkflowStore store,DataSourceTransactionManager manager) {
        return new WorkflowService(store,new TransactionTemplate(manager),
            new BigDecimal(env.getProperty("CREDIT_DEMO_RECOMMENDATION_CAP","5000000")),
            new BigDecimal(env.getProperty("CREDIT_DEMO_RECOMMENDATION_RATE","0.05")));
    }
    @Bean SmsSender localSmsSender() { return new LocalOtpOutbox(Path.of(required("CREDIT_DEMO_ROOT"))); }
    @Bean AgreementService agreements(WorkflowService workflow,SmsSender sender) { return new AgreementService(workflow,sender,required("CREDIT_DEMO_OTP_PEPPER")); }
    @Bean SecurityFilterChain localSecurity(HttpSecurity http,JsonMapper json) throws Exception {
        AuthenticationEntryPoint unauthorized=(request,response,cause)->{
            response.setStatus(401);response.setContentType("application/json;charset=UTF-8");
            response.getWriter().write(json.writeValueAsString(new ErrorResponse("UNAUTHORIZED","인증이 필요합니다.")));
        };
        AccessDeniedHandler forbidden=(request,response,cause)->{
            response.setStatus(403);response.setContentType("application/json;charset=UTF-8");
            response.getWriter().write(json.writeValueAsString(new ErrorResponse("FORBIDDEN","접근이 거부되었습니다.")));
        };
        // Cookie + explicit header CSRF token retained for Basic-authenticated browser clients.
        http.sessionManagement(s->s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .formLogin(f->f.disable()).httpBasic(b->b.authenticationEntryPoint(unauthorized))
            .csrf(c->c.csrfTokenRepository(CookieCsrfTokenRepository.withHttpOnlyFalse()).csrfTokenRequestHandler(new CsrfTokenRequestAttributeHandler()))
            .authorizeHttpRequests(a->a.requestMatchers("/health","/health/ready").permitAll()
                .requestMatchers("/api/credit/auth").authenticated()
                .requestMatchers("/api/credit/analysis-worker/**").hasAuthority("CREDIT_ANALYSIS_WORKER")
                .requestMatchers("/api/credit/staff/**").hasAuthority("CREDIT_APPROVER")
                .requestMatchers("/api/credit/**").hasAuthority("CREDIT_CUSTOMER").anyRequest().denyAll())
            .exceptionHandling(e->e.authenticationEntryPoint(unauthorized).accessDeniedHandler(forbidden));
        return http.build();
    }
    private String required(String key) {
        String value=env.getProperty(key);
        if(value==null || value.isBlank()) throw new IllegalArgumentException("Missing dedicated demo configuration: "+key);
        return value;
    }
}
