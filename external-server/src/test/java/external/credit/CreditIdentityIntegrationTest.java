package external.credit;

import external.employee.*;
import external.security.*;
import java.time.*;
import java.util.*;
import javax.crypto.spec.SecretKeySpec;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.*;
import org.springframework.context.annotation.*;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockServletContext;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import tools.jackson.databind.json.JsonMapper;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Existing real SecurityConfig and signed fixture JWT; no team DB, passwords, Redis or production keys. */
class CreditIdentityIntegrationTest {
    static final byte[] KEY=new byte[32];static {new java.security.SecureRandom().nextBytes(KEY);}
    AnnotationConfigWebApplicationContext context;MockMvc mvc;CreditIdentityClient client;RoleRepository roles;
    @Configuration @EnableWebMvc @EnableWebSecurity static class Fixture {
        @Bean JwtDecoder jwtDecoder(){return NimbusJwtDecoder.withSecretKey(new SecretKeySpec(KEY,"HmacSHA256")).macAlgorithm(MacAlgorithm.HS256).build();}
        @Bean SecurityErrorHandler errors(){return new SecurityErrorHandler(JsonMapper.builder().build());}
        @Bean CreditIdentityClient client(){return mock(CreditIdentityClient.class);}
        @Bean RoleRepository roles(){return mock(RoleRepository.class);}
        @Bean CreditIdentityController controller(CreditIdentityClient c,RoleRepository r){return new CreditIdentityController(c,r);}
    }
    @BeforeEach void start(){context=new AnnotationConfigWebApplicationContext();context.setServletContext(new MockServletContext());context.register(Fixture.class,SecurityConfig.class);context.refresh();mvc=MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();client=context.getBean(CreditIdentityClient.class);roles=context.getBean(RoleRepository.class);when(client.resolve(any())).thenReturn(Map.of("identityId",UUID.randomUUID().toString()));}
    @AfterEach void close(){context.close();}
    String jwt(String role,long id,boolean expired){
        var encoder=new NimbusJwtEncoder(new com.nimbusds.jose.jwk.source.ImmutableSecret<>(new SecretKeySpec(KEY,"HmacSHA256")));
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(),JwtClaimsSet.builder().subject(Long.toString(id)).claim("role",role).issuedAt(Instant.now().minusSeconds(600)).expiresAt(Instant.now().plusSeconds(expired?-300:600)).build())).getTokenValue();
    }
    @Test void anonymousExpiredAndForgedJwtBlocked()throws Exception{
        mvc.perform(post("/api/customer/credit/identity").with(csrf())).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/customer/credit/identity").header("Authorization","Bearer "+jwt("CUSTOMER",7,true))).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/customer/credit/identity").header("Authorization","Bearer forged")).andExpect(status().isUnauthorized());verifyNoInteractions(client);
    }
    @Test void roleMixingBlocked()throws Exception{
        mvc.perform(post("/api/staff/credit/identity").header("Authorization","Bearer "+jwt("CUSTOMER",7,false))).andExpect(status().isForbidden());
        mvc.perform(post("/api/customer/credit/identity").header("Authorization","Bearer "+jwt("STAFF",7,false))).andExpect(status().isForbidden());verifyNoInteractions(client);
    }
    @Test void verifiedSubjectIgnoresForgedIdentityHeaders()throws Exception{
        mvc.perform(post("/api/customer/credit/identity").header("Authorization","Bearer "+jwt("CUSTOMER",7,false)).header("X-Fink-Subject","999").header("X-Fink-Capability","CREDIT_APPROVE").contentType("application/json").content("{\"memberId\":999}")).andExpect(status().isOk());
        verify(client).resolve(argThat(s->s.id()==7&&s.kind().equals("CUSTOMER")&&s.grade()==null));verifyNoInteractions(roles);
    }
    @Test void staffCookieRequiresExistingCsrfAndCurrentGrade()throws Exception{
        var role=mock(RoleEntity.class);when(role.getRole()).thenReturn("팀장");when(role.isLeader()).thenReturn(true);when(roles.findNowRole(eq(8L),any())).thenReturn(Optional.of(role));var cookie=new Cookie("accessToken",jwt("STAFF",8,false));
        mvc.perform(post("/api/staff/credit/identity").cookie(cookie)).andExpect(status().isForbidden());
        mvc.perform(post("/api/staff/credit/identity").cookie(cookie).with(csrf())).andExpect(status().isOk());verify(client).resolve(argThat(s->s.id()==8&&s.grade().equals("TEAM_LEADER")));
    }
    @Test void memberCannotClaimLeaderAndRoleLookupFailureDenies()throws Exception{
        var role=mock(RoleEntity.class);when(role.getRole()).thenReturn("사원");when(roles.findNowRole(eq(8L),any())).thenReturn(Optional.of(role));
        mvc.perform(post("/api/staff/credit/identity").header("Authorization","Bearer "+jwt("STAFF",8,false)).header("X-Fink-Staff-Grade","TEAM_LEADER")).andExpect(status().isOk());verify(client).resolve(argThat(s->s.grade().equals("STAFF_MEMBER")));
        reset(client);when(roles.findNowRole(eq(8L),any())).thenThrow(new IllegalStateException());
        mvc.perform(post("/api/staff/credit/identity").header("Authorization","Bearer "+jwt("STAFF",8,false))).andExpect(status().isForbidden());verifyNoInteractions(client);
    }
    @Test void optionalClientConstructsWithoutSettingsAndFailsOnlyCreditRequest(){
        var empty=new org.springframework.beans.factory.support.DefaultListableBeanFactory();var actual=new CreditIdentityClient(new MockEnvironment(),empty.getBeanProvider(org.springframework.boot.ssl.SslBundles.class),JsonMapper.builder().build());
        assertEquals(503,assertThrows(CreditIdentityClient.Failure.class,()->actual.resolve(new CreditIdentityClient.Subject(7,"CUSTOMER",null,Instant.now().plusSeconds(30)))).status);
    }
    @Test void realIsolatedMtlsClientWhenFixtureProvided()throws Exception{
        String url=System.getenv("CREDIT_TEST_BRIDGE_URL");org.junit.jupiter.api.Assumptions.assumeTrue(url!=null,"Isolated mTLS fixture not provided");
        var uri=java.net.URI.create(url);assertEquals("127.0.0.1",uri.getHost());assertEquals(18082,uri.getPort());
        var directory=java.nio.file.Path.of(System.getenv("CREDIT_TEST_CERT_DIR")).toRealPath();
        assertTrue(directory.startsWith(java.nio.file.Path.of("../credit-extension/.local").toRealPath()));
        char[] password=System.getenv("CREDIT_TEST_P12_PASSWORD").toCharArray();
        var keys=java.security.KeyStore.getInstance("PKCS12");try(var input=java.nio.file.Files.newInputStream(directory.resolve("client.p12"))){keys.load(input,password);}
        var km=javax.net.ssl.KeyManagerFactory.getInstance(javax.net.ssl.KeyManagerFactory.getDefaultAlgorithm());km.init(keys,password);
        var trust=java.security.KeyStore.getInstance(java.security.KeyStore.getDefaultType());trust.load(null,null);
        try(var input=java.nio.file.Files.newInputStream(directory.resolve("ca.crt"))){trust.setCertificateEntry("isolated-ca",java.security.cert.CertificateFactory.getInstance("X.509").generateCertificate(input));}
        var tm=javax.net.ssl.TrustManagerFactory.getInstance(javax.net.ssl.TrustManagerFactory.getDefaultAlgorithm());tm.init(trust);
        var tls=javax.net.ssl.SSLContext.getInstance("TLS");tls.init(km.getKeyManagers(),tm.getTrustManagers(),null);
        var bundle=mock(org.springframework.boot.ssl.SslBundle.class);when(bundle.createSslContext()).thenReturn(tls);
        var bundles=mock(org.springframework.boot.ssl.SslBundles.class);when(bundles.getBundle("internal")).thenReturn(bundle);
        var beans=new org.springframework.beans.factory.support.DefaultListableBeanFactory();beans.registerSingleton("isolatedBundles",bundles);
        var actual=new CreditIdentityClient(new MockEnvironment().withProperty("credit.identity.enabled","true").withProperty("credit.identity.url",url),beans.getBeanProvider(org.springframework.boot.ssl.SslBundles.class),JsonMapper.builder().build());
        long subject=Long.parseLong(System.getenv("CREDIT_TEST_SUBJECT"));
        var customer=new CreditIdentityClient.Subject(subject,"CUSTOMER",null,Instant.now().plusSeconds(60));
        assertEquals(actual.resolve(customer).get("identityId"),actual.resolve(customer).get("identityId"));
        var staff=actual.resolve(new CreditIdentityClient.Subject(subject,"STAFF","STAFF_MEMBER",Instant.now().plusSeconds(60)));
        assertFalse(((List<?>)staff.get("authorities")).contains("CREDIT_APPROVER"));
        var leader=actual.resolve(new CreditIdentityClient.Subject(subject,"STAFF","TEAM_LEADER",Instant.now().plusSeconds(60)));
        assertTrue(((List<?>)leader.get("authorities")).contains("CREDIT_APPROVER"));
        when(client.resolve(any())).thenAnswer(invocation->actual.resolve(invocation.getArgument(0)));
        mvc.perform(post("/api/customer/credit/identity").header("Authorization","Bearer "+jwt("CUSTOMER",subject,false)).header("X-Fink-Subject","999"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.identityId").value(actual.resolve(customer).get("identityId").toString()));
        var grade=mock(RoleEntity.class);when(grade.getRole()).thenReturn("팀장");when(grade.isLeader()).thenReturn(true);when(roles.findNowRole(eq(subject),any())).thenReturn(Optional.of(grade));
        mvc.perform(post("/api/staff/credit/identity").cookie(new Cookie("accessToken",jwt("STAFF",subject,false))).with(csrf()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.authorities").isArray());
    }
}
