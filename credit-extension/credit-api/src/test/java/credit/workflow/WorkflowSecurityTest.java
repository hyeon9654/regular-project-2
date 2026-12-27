package credit.workflow;

import credit.config.LocalDemoConfiguration;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import static org.assertj.core.api.Assertions.*;

class WorkflowSecurityTest {
    MockEnvironment safe() {
        var env=new MockEnvironment().withProperty("CREDIT_LOCAL_DEMO_ENABLED","true")
            .withProperty("server.address","127.0.0.1").withProperty("credit.infrastructure-enabled","true")
            .withProperty("credit.database-enabled","true").withProperty("credit.redis-enabled","false");
        env.setActiveProfiles("local-demo"); return env;
    }
    @Test void explicit_loopback_profile_and_independent_database_required() {
        assertThatCode(()->LocalDemoConfiguration.assertSafe(safe())).doesNotThrowAnyException();
        for(var pair:List.of(new String[]{"CREDIT_LOCAL_DEMO_ENABLED","false"},new String[]{"server.address","0.0.0.0"},
                new String[]{"credit.infrastructure-enabled","false"},new String[]{"credit.database-enabled","false"},new String[]{"credit.redis-enabled","true"})) {
            assertThatThrownBy(()->LocalDemoConfiguration.assertSafe(safe().withProperty(pair[0],pair[1]))).isInstanceOf(IllegalStateException.class);
        }
        var prod=safe();prod.setActiveProfiles("local-demo","production");
        assertThatThrownBy(()->LocalDemoConfiguration.assertSafe(prod)).isInstanceOf(IllegalStateException.class);
    }
    @Test void authenticated_identity_and_authority_are_both_required() {
        UUID id=UUID.randomUUID();var actors=new DemoActors(Map.of("customer",id));
        try {
            assertThatThrownBy(()->actors.require("CREDIT_CUSTOMER")).isInstanceOf(WorkflowFailure.class);
            SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("customer","unused",List.of(new SimpleGrantedAuthority("CREDIT_CUSTOMER"))));
            assertThat(actors.require("CREDIT_CUSTOMER")).isEqualTo(id);
            assertThatThrownBy(()->actors.require("CREDIT_APPROVER")).isInstanceOf(WorkflowFailure.class);
            SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("forged","unused",List.of(new SimpleGrantedAuthority("CREDIT_APPROVER"))));
            assertThatThrownBy(()->actors.require("CREDIT_APPROVER")).isInstanceOf(WorkflowFailure.class);
        } finally { SecurityContextHolder.clearContext(); }
    }
    @Test void otp_verifier_is_bound_to_customer_application_challenge_conditions_and_terms() {
        var service=new AgreementService(null,null,"unit-test-only-non-production-secret-value");
        UUID actor=UUID.randomUUID(),app=UUID.randomUUID(),challenge=UUID.randomUUID();
        var consent=new HashMap<String,Object>(Map.of("conditions_version",UUID.randomUUID().toString(),"terms_version","TEST"));
        String hash=service.verifier(actor,app,challenge,consent,"000000");
        assertThat(hash).matches("[0-9a-f]{64}");
        assertThat(service.verifier(UUID.randomUUID(),app,challenge,consent,"000000")).isNotEqualTo(hash);
        assertThat(service.verifier(actor,UUID.randomUUID(),challenge,consent,"000000")).isNotEqualTo(hash);
        assertThat(service.verifier(actor,app,UUID.randomUUID(),consent,"000000")).isNotEqualTo(hash);
        assertThat(service.verifier(actor,app,challenge,consent,"000001")).isNotEqualTo(hash);
        consent.put("terms_version","CHANGED");
        assertThat(service.verifier(actor,app,challenge,consent,"000000")).isNotEqualTo(hash);
    }
}
