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
        @Bean external.auth.DemoAccount demoAccounts(){return new external.auth.DemoAccount("FIXTURE-DEMO","");}
        @Bean EmployeeRepository employees(){var repository=mock(EmployeeRepository.class);var employee=mock(EmployeeEntity.class);when(employee.getEmployeeNo()).thenReturn("FIXTURE-REAL");when(repository.findById(anyLong())).thenReturn(Optional.of(employee));return repository;}
        @Bean CreditIdentityController controller(CreditIdentityClient c,RoleRepository r){return new CreditIdentityController(c,r);}
    }
    @Configuration static class FinancialFixture {
        @Bean CreditPlatformSnapshotService platform(){return mock(CreditPlatformSnapshotService.class);}
        @Bean CreditPlatformSnapshotController platformController(CreditIdentityController identities,CreditIdentityClient client,CreditPlatformSnapshotService platform){return new CreditPlatformSnapshotController(identities,client,platform);}
    }
    @BeforeEach void start(){context=new AnnotationConfigWebApplicationContext();context.setServletContext(new MockServletContext());context.register(Fixture.class,FinancialFixture.class,SecurityConfig.class);context.refresh();mvc=MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();client=context.getBean(CreditIdentityClient.class);roles=context.getBean(RoleRepository.class);when(client.resolve(any())).thenReturn(Map.of("identityId",UUID.randomUUID().toString()));}
    @AfterEach void close(){context.close();}
    @Test void demoEmployeeCannotBecomeCreditApproverEvenWithLeaderRole()throws Exception{
        var controller=context.getBean(CreditIdentityController.class);
        controller.demoAccounts(new external.auth.DemoAccount("FIXTURE-DEMO",""));
        var employees=mock(external.employee.EmployeeRepository.class);controller.employees(employees);
        var employee=mock(external.employee.EmployeeEntity.class);when(employee.getEmployeeNo()).thenReturn("FIXTURE-DEMO");when(employees.findById(8L)).thenReturn(Optional.of(employee));
        var role=mock(RoleEntity.class);when(role.getRole()).thenReturn("팀장");when(role.isLeader()).thenReturn(true);when(roles.findNowRole(eq(8L),any())).thenReturn(Optional.of(role));
        mvc.perform(post("/api/staff/credit/identity").header("Authorization","Bearer "+jwt("STAFF",8,false))).andExpect(status().isForbidden());verifyNoInteractions(client);
        when(employee.getEmployeeNo()).thenReturn("FIXTURE-REAL");mvc.perform(post("/api/staff/credit/identity").header("Authorization","Bearer "+jwt("STAFF",8,false))).andExpect(status().isOk());
    }
    @Test void demoReviewSwitchOpensOnlyDuringDemoPeriod()throws Exception{
        var controller=context.getBean(CreditIdentityController.class);
        var employees=mock(external.employee.EmployeeRepository.class);controller.employees(employees);
        var employee=mock(external.employee.EmployeeEntity.class);when(employee.getEmployeeNo()).thenReturn("FIXTURE-DEMO");when(employees.findById(8L)).thenReturn(Optional.of(employee));
        var role=mock(RoleEntity.class);when(role.getRole()).thenReturn("팀장");when(role.isLeader()).thenReturn(true);when(roles.findNowRole(eq(8L),any())).thenReturn(Optional.of(role));
        String future=java.time.LocalDateTime.now().plusHours(1).withNano(0).toString(),past=java.time.LocalDateTime.now().minusMinutes(1).withNano(0).toString();
        controller.demoAccounts(new external.auth.DemoAccount("FIXTURE-DEMO",future));
        mvc.perform(post("/api/staff/credit/identity").header("Authorization","Bearer "+jwt("STAFF",8,false))).andExpect(status().isForbidden());verifyNoInteractions(client);
        controller.demoReview(true);controller.demoAccounts(new external.auth.DemoAccount("FIXTURE-DEMO",past));
        mvc.perform(post("/api/staff/credit/identity").header("Authorization","Bearer "+jwt("STAFF",8,false))).andExpect(status().isForbidden());verifyNoInteractions(client);
        controller.demoAccounts(new external.auth.DemoAccount("FIXTURE-DEMO",future));
        mvc.perform(post("/api/staff/credit/identity").header("Authorization","Bearer "+jwt("STAFF",8,false))).andExpect(status().isOk());verify(client).resolve(argThat(s->s.id()==8&&s.grade().equals("TEAM_LEADER")));
    }
    @Test void missingDemoPolicyCannotGrantStaffIdentity()throws Exception{
        var role=mock(RoleEntity.class);when(role.getRole()).thenReturn("팀장");when(role.isLeader()).thenReturn(true);when(roles.findNowRole(eq(8L),any())).thenReturn(Optional.of(role));
        context.getBean(CreditIdentityController.class).demoAccounts(null);
        mvc.perform(post("/api/staff/credit/identity").header("Authorization","Bearer "+jwt("STAFF",8,false))).andExpect(status().isForbidden());verifyNoInteractions(client);
    }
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
    @Test void financialProxyIsAnExplicitAllowlistWithVerifiedIdentity()throws Exception{
        when(client.finance(any(),any(),any(),any())).thenReturn(List.of());
        mvc.perform(get("/api/customer/credit/contracts").header("Authorization","Bearer "+jwt("CUSTOMER",7,false)).header("X-Fink-Subject","999"))
          .andExpect(status().isOk());verify(client).finance(argThat(s->s.id()==7),eq(CreditIdentityClient.Operation.CONTRACTS),isNull(),isNull());
        reset(client);mvc.perform(get("/api/customer/credit/contracts/"+UUID.randomUUID()+"/arbitrary-url").header("Authorization","Bearer "+jwt("CUSTOMER",7,false))).andExpect(status().isNotFound());verifyNoInteractions(client);
        var actual=new CreditIdentityClient(new MockEnvironment(),new org.springframework.beans.factory.support.DefaultListableBeanFactory().getBeanProvider(org.springframework.boot.ssl.SslBundles.class),JsonMapper.builder().build());
        var customer=new CreditIdentityClient.Subject(7,"CUSTOMER",null,Instant.now().plusSeconds(20));
        assertEquals(403,assertThrows(CreditIdentityClient.Failure.class,()->actual.finance(customer,CreditIdentityClient.Operation.STAFF_CONTRACTS,null,null)).status);
        assertEquals(400,assertThrows(CreditIdentityClient.Failure.class,()->actual.finance(customer,CreditIdentityClient.Operation.CONTRACT,null,null)).status);
    }
    @Test void decisionsRequireExistingCookieCsrfAndCurrentTeamLeader()throws Exception{
        var role=mock(RoleEntity.class);when(role.getRole()).thenReturn("사원");when(roles.findNowRole(eq(8L),any())).thenReturn(Optional.of(role));
        var cookie=new Cookie("accessToken",jwt("STAFF",8,false));String path="/api/staff/credit/applications/"+UUID.randomUUID()+"/decision";
        mvc.perform(post(path).cookie(cookie).contentType("application/json").content("{\"approve\":false,\"reason\":\"fixture\"}")).andExpect(status().isForbidden());
        mvc.perform(post(path).cookie(cookie).with(csrf()).contentType("application/json").content("{\"approve\":false,\"reason\":\"fixture\"}")).andExpect(status().isForbidden());verifyNoInteractions(client);
        when(role.getRole()).thenReturn("팀장");when(role.isLeader()).thenReturn(true);when(client.finance(any(),eq(CreditIdentityClient.Operation.DECISION),any(),any())).thenReturn(Map.of("status","REJECTED"));
        mvc.perform(post(path).cookie(cookie).with(csrf()).contentType("application/json").content("{\"approve\":false,\"reason\":\"fixture\"}")).andExpect(status().isOk());
        verify(client).finance(argThat(s->s.grade().equals("TEAM_LEADER")),eq(CreditIdentityClient.Operation.DECISION),any(),argThat(b->!b.containsKey("snapshot")));
    }
    @Test void realFinancialProxyOverMtlsWhenFixtureProvided()throws Exception{
        String url=System.getenv("CREDIT_TEST_BRIDGE_URL");Assumptions.assumeTrue(url!=null&&"true".equals(System.getenv("CREDIT_TEST_FULL_SCHEMA")),"Full isolated bridge fixture not provided");
        var uri=java.net.URI.create(url);assertEquals("127.0.0.1",uri.getHost());assertEquals(18082,uri.getPort());
        var directory=java.nio.file.Path.of(System.getenv("CREDIT_TEST_CERT_DIR")).toRealPath();assertTrue(directory.startsWith(java.nio.file.Path.of("../credit-extension/.local").toRealPath()));
        char[] password=System.getenv("CREDIT_TEST_P12_PASSWORD").toCharArray();var keys=java.security.KeyStore.getInstance("PKCS12");try(var in=java.nio.file.Files.newInputStream(directory.resolve("client.p12"))){keys.load(in,password);}
        var km=javax.net.ssl.KeyManagerFactory.getInstance(javax.net.ssl.KeyManagerFactory.getDefaultAlgorithm());km.init(keys,password);
        var trust=java.security.KeyStore.getInstance(java.security.KeyStore.getDefaultType());trust.load(null,null);try(var in=java.nio.file.Files.newInputStream(directory.resolve("ca.crt"))){trust.setCertificateEntry("isolated-ca",java.security.cert.CertificateFactory.getInstance("X.509").generateCertificate(in));}
        var tm=javax.net.ssl.TrustManagerFactory.getInstance(javax.net.ssl.TrustManagerFactory.getDefaultAlgorithm());tm.init(trust);var tls=javax.net.ssl.SSLContext.getInstance("TLS");tls.init(km.getKeyManagers(),tm.getTrustManagers(),null);
        var bundle=mock(org.springframework.boot.ssl.SslBundle.class);when(bundle.createSslContext()).thenReturn(tls);var bundles=mock(org.springframework.boot.ssl.SslBundles.class);when(bundles.getBundle("internal")).thenReturn(bundle);var beans=new org.springframework.beans.factory.support.DefaultListableBeanFactory();beans.registerSingleton("fixture",bundles);
        var actual=new CreditIdentityClient(new MockEnvironment().withProperty("credit.identity.enabled","true").withProperty("credit.identity.url",url),beans.getBeanProvider(org.springframework.boot.ssl.SslBundles.class),JsonMapper.builder().build());
        when(client.finance(any(),any(),any(),any())).thenAnswer(i->actual.finance(i.getArgument(0),i.getArgument(1),i.getArgument(2),i.getArgument(3)));
        long subject=Long.parseLong(System.getenv("CREDIT_TEST_SUBJECT"));var platform=context.getBean(CreditPlatformSnapshotService.class);
        // Complete lifecycle evidence is an explicit fixture, NOT something the current real AccountSummary supplies.
        when(platform.read(subject)).thenAnswer(i->new CreditPlatformSnapshotService.Snapshot(subject,true,"FINK_LIVE",Instant.now(),"CLEAR","CLEAR",List.of(new CreditPlatformSnapshotService.Account(77,"ACTIVE","CLEAR","ISOLATED_FIXTURE"))));
        String bearer="Bearer "+jwt("CUSTOMER",subject,false);
        var response=mvc.perform(post("/api/customer/credit/applications").header("Authorization",bearer).header("X-Fink-Subject","999").contentType("application/json").content("{\"requestedLimit\":5000000,\"paymentDay\":10,\"accountId\":77}"))
          .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("SUBMITTED")).andReturn().getResponse().getContentAsString();
        var app=JsonMapper.builder().build().readValue(response,Map.class);String id=app.get("application_id").toString();
        var grade=mock(RoleEntity.class);when(grade.getRole()).thenReturn("팀장");when(grade.isLeader()).thenReturn(true);when(roles.findNowRole(eq(subject+100),any())).thenReturn(Optional.of(grade));var staffCookie=new Cookie("accessToken",jwt("STAFF",subject+100,false));
        mvc.perform(post("/api/staff/credit/applications/"+id+"/decision").cookie(staffCookie).with(csrf()).contentType("application/json").content("{\"approve\":true,\"approvedLimit\":5000000,\"approvedRate\":0.08,\"reason\":\"isolated integration\"}"))
          .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("APPROVED"));
        var contracts=mvc.perform(get("/api/customer/credit/contracts").header("Authorization",bearer)).andExpect(status().isOk()).andExpect(jsonPath("$[0].status").value("AGREEMENT_PENDING")).andExpect(jsonPath("$[0].used_principal").value(0)).andExpect(jsonPath("$[0].dates_provisional").value(true)).andReturn().getResponse().getContentAsString();
        String contract=((Map<?,?>)JsonMapper.builder().build().readValue(contracts,List.class).get(0)).get("contract_id").toString();
        mvc.perform(get("/api/customer/credit/contracts/"+contract).header("Authorization","Bearer "+jwt("CUSTOMER",subject+1,false))).andExpect(status().isNotFound());
        mvc.perform(post("/api/customer/credit/contracts/"+contract+"/activate").header("Authorization",bearer)).andExpect(status().isServiceUnavailable());
        mvc.perform(get("/api/customer/credit/applications/"+id+"/reviews").header("Authorization",bearer)).andExpect(status().isOk()).andExpect(jsonPath("$[0].decision").value("APPROVED"));
        when(grade.getRole()).thenReturn("사원");when(grade.isLeader()).thenReturn(false);
        mvc.perform(post("/api/staff/credit/applications/"+id+"/decision").cookie(staffCookie).with(csrf()).contentType("application/json").content("{\"approve\":false,\"reason\":\"fixture\"}")).andExpect(status().isForbidden());
        mvc.perform(get("/api/customer/credit/contracts/"+contract).header("Authorization",bearer)).andExpect(status().isOk());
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
