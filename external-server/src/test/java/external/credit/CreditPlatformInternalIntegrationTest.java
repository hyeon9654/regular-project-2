package external.credit;
import external.security.SecurityConfig;
import org.junit.jupiter.api.*;
import org.springframework.context.annotation.*;
import org.springframework.mock.web.MockServletContext;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import java.security.cert.X509Certificate;
import javax.security.auth.x500.X500Principal;
import java.util.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;

/** X509 filter contract only; certificate request attributes here are fixtures, not real TLS. */
class CreditPlatformInternalIntegrationTest {
 @Configuration static class Fixture {
  @Bean CreditPlatformSnapshotService snapshot(){return mock(CreditPlatformSnapshotService.class);}
  @Bean CreditPlatformInternalController internal(CreditPlatformSnapshotService s){return new CreditPlatformInternalController(s);}
  @Bean CreditFundingService funding(){return mock(CreditFundingService.class);}
  @Bean CreditFundingController fundingController(CreditFundingService f){return new CreditFundingController(f);}
 }
 AnnotationConfigWebApplicationContext context;MockMvc mvc;
 @BeforeEach void start(){context=new AnnotationConfigWebApplicationContext();context.setServletContext(new MockServletContext());context.getEnvironment().getPropertySources().addFirst(new org.springframework.core.env.MapPropertySource("tls-fixture",Map.of("server.ssl.client-auth","need","server.ssl.bundle","fixture")));context.register(CreditIdentityIntegrationTest.Fixture.class,Fixture.class,SecurityConfig.class);context.refresh();mvc=MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();when(context.getBean(CreditPlatformSnapshotService.class).read(7)).thenReturn(new CreditPlatformSnapshotService.Snapshot(7,true,"FINK_LIVE",java.time.Instant.now(),"UNKNOWN","UNKNOWN",List.of()));}
 @AfterEach void stop(){context.close();}
 X509Certificate cert(String cn){var c=mock(X509Certificate.class);var name=new X500Principal("CN="+cn);when(c.getSubjectX500Principal()).thenReturn(name);when(c.getSubjectDN()).thenReturn(name);return c;}
 @Test void headersAndCustomerTokensAreNotServiceAuthentication()throws Exception{mvc.perform(get("/internal/credit-platform/customers/7").secure(true).header("X-Fink-Subject","7")).andExpect(status().isUnauthorized());mvc.perform(get("/internal/credit-platform/customers/7").secure(true).header("Authorization","Bearer "+new CreditIdentityIntegrationTest().jwt("CUSTOMER",7,false))).andExpect(status().isUnauthorized());}
 @Test void correctCertificateUsesSnapshotButWrongServiceIsRejected()throws Exception{mvc.perform(get("/internal/credit-platform/customers/7").secure(true).requestAttr("jakarta.servlet.request.X509Certificate",new X509Certificate[]{cert("fink-credit")})).andExpect(status().isOk()).andExpect(jsonPath("$.source").value("FINK_LIVE"));mvc.perform(get("/internal/credit-platform/customers/7").secure(true).requestAttr("jakarta.servlet.request.X509Certificate",new X509Certificate[]{cert("wrong-service")})).andExpect(status().isUnauthorized());}
 @Test void unrelatedPrivatePathsStayDenied()throws Exception{mvc.perform(post("/internal/credit-platform/arbitrary").secure(true).requestAttr("jakarta.servlet.request.X509Certificate",new X509Certificate[]{cert("fink-credit")})).andExpect(status().isForbidden());}
 @Test void fundingBackchannelCannotBeOpenedByHeaders()throws Exception{
  var service=context.getBean(CreditFundingService.class);when(service.lookup(anyMap())).thenReturn(Map.of("state","UNKNOWN"));
  mvc.perform(post("/internal/credit-platform/funding/lookup").secure(true).contentType("application/json").content("{}").header("X-Fink-Subject","7")).andExpect(status().isUnauthorized());verifyNoInteractions(service);
  mvc.perform(post("/internal/credit-platform/funding/lookup").secure(true).contentType("application/json").content("{}").requestAttr("jakarta.servlet.request.X509Certificate",new X509Certificate[]{cert("fink-credit")})).andExpect(status().isOk()).andExpect(jsonPath("$.state").value("UNKNOWN"));
 }
 // 여신 서비스가 넘긴 추적번호만 이어 쓰고 , TLS 가 아니거나 모양이 다르면 새로 만든다
 @Test void traceNumberIsContinuedOnlyOverTheCreditConnection()throws Exception{
  String trace="0a1b2c3d-0000-4000-8000-000000000002";var certificate=new X509Certificate[]{cert("fink-credit")};
  org.junit.jupiter.api.Assertions.assertEquals(trace,mvc.perform(get("/internal/credit-platform/customers/7").secure(true).header("X-Fink-Trace-Id",trace).requestAttr("jakarta.servlet.request.X509Certificate",certificate)).andExpect(status().isOk()).andReturn().getResponse().getHeader("X-Request-Id"));
  org.junit.jupiter.api.Assertions.assertNotEquals(trace,mvc.perform(get("/internal/credit-platform/customers/7").header("X-Fink-Trace-Id",trace)).andExpect(status().isUnauthorized()).andReturn().getResponse().getHeader("X-Request-Id"));
  org.junit.jupiter.api.Assertions.assertNotEquals("x y",mvc.perform(get("/internal/credit-platform/customers/7").secure(true).header("X-Fink-Trace-Id","x y").requestAttr("jakarta.servlet.request.X509Certificate",certificate)).andReturn().getResponse().getHeader("X-Request-Id"));
 }
 @Test void plainHttpRejectsEvenCertificateAttributes()throws Exception{mvc.perform(get("/internal/credit-platform/customers/7").requestAttr("jakarta.servlet.request.X509Certificate",new X509Certificate[]{cert("fink-credit")})).andExpect(status().isUnauthorized());}

}
