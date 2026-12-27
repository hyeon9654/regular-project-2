package credit.integration;
import credit.identity.FinkIdentityAccess;
import credit.workflow.WorkflowFailure;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.junit.jupiter.api.Assertions.*;
class FinkFinanceControllerTest {
 final FinkIdentityAccess actors=mock(FinkIdentityAccess.class);final JdbcTemplate jdbc=mock(JdbcTemplate.class);
 final FinkFinanceController controller=new FinkFinanceController(actors,jdbc);final UUID party=UUID.randomUUID();
 @Test void missingSchemaFailsBeforeFinancialReads(){when(actors.customer()).thenReturn(party);when(jdbc.queryForObject(anyString(),eq(Boolean.class))).thenReturn(false);assertEquals(503,assertThrows(WorkflowFailure.class,()->controller.contracts()).status());verify(jdbc,never()).queryForList(anyString(),any(Object[].class));}
 @Test void readsScopeToVerifiedPartyAndExcludeTestContracts(){
  when(actors.customer()).thenReturn(party);when(jdbc.queryForObject(anyString(),eq(Boolean.class))).thenReturn(true);
  when(jdbc.queryForList(anyString(),eq(party))).thenReturn(List.of());assertTrue(controller.contracts().isEmpty());
  verify(jdbc).queryForList(argThat(s->s.contains("fink_contract_binding")&&s.contains("p.source='FINK'")&&s.contains("b.identity_id=?")),eq(party));
 }
 @Test void missingOwnerCannotQueryInvoicesOrMoveMoney(){when(actors.customer()).thenReturn(party);when(jdbc.queryForObject(anyString(),eq(Boolean.class))).thenReturn(true);assertEquals(404,assertThrows(WorkflowFailure.class,()->controller.detail(UUID.randomUUID(),"invoices")).status());assertEquals(404,assertThrows(WorkflowFailure.class,()->controller.blockedMoney(UUID.randomUUID())).status());}
 @Test void staffApprovalIsRequiredBeforeDependencyRejection(){doThrow(new WorkflowFailure("FORBIDDEN",403)).when(actors).approvingStaff();assertEquals(403,assertThrows(WorkflowFailure.class,()->controller.decide(UUID.randomUUID(),null)).status());verifyNoInteractions(jdbc);}
 @Test void applicationsFailClosedWithoutFixtureFallback(){when(actors.customer()).thenReturn(party);assertEquals(503,assertThrows(WorkflowFailure.class,()->controller.apply(null)).status());verifyNoInteractions(jdbc);}

 // Real Spring Security chain with mocked servlet TLS evidence/JDBC, not a TLS handshake or live Fink login.
 @org.springframework.context.annotation.Configuration
 @org.springframework.security.config.annotation.web.configuration.EnableWebSecurity
 static class SecurityFixture {
  @org.springframework.context.annotation.Bean java.time.Clock clock(){return java.time.Clock.fixed(java.time.Instant.parse("2026-12-27T01:00:00Z"),java.time.ZoneOffset.UTC);}
  @org.springframework.context.annotation.Bean JdbcTemplate jdbcTemplate(){return mock(JdbcTemplate.class);}
  @org.springframework.context.annotation.Bean FinkFinanceController finance(credit.identity.FinkIdentityAccess access,JdbcTemplate jdbc){return new FinkFinanceController(access,jdbc);}
 }
 org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder trusted(String method,String path,String kind,boolean leader){
  var cert=mock(java.security.cert.X509Certificate.class);when(cert.getSubjectX500Principal()).thenReturn(new javax.security.auth.x500.X500Principal("CN=external-server,O=Fink"));
  var r=org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request(org.springframework.http.HttpMethod.valueOf(method),path)
   .secure(true).requestAttr("jakarta.servlet.request.X509Certificate",new java.security.cert.X509Certificate[]{cert})
   .header("X-Fink-Issuer","fink-server1").header("X-Fink-Audience","fink-credit").header("X-Fink-Subject","7").header("X-Fink-Kind",kind)
   .header("X-Fink-Capability",leader?"CREDIT_APPROVE":"NONE").header("X-Fink-Verified-At","1798333199").header("X-Fink-Expires-At","1798333220");
  if(kind.equals("STAFF"))r.header("X-Fink-Staff-Grade",leader?"TEAM_LEADER":"STAFF_MEMBER");return r;
 }
 @Test void financialRoutesEnforceTheBridgeSecurityChain()throws Exception{
  try(var context=new org.springframework.web.context.support.AnnotationConfigWebApplicationContext()){
   var env=new org.springframework.mock.env.MockEnvironment();env.setActiveProfiles("fink-bridge");
   for(var p:Map.of("credit.bridge.enabled","true","credit.bridge.approval-enabled","true","server.ssl.enabled","true","server.ssl.client-auth","need","server.ssl.bundle","fixture","credit.infrastructure-enabled","true","credit.database-enabled","true").entrySet())env.withProperty(p.getKey(),p.getValue());
   context.setEnvironment(env);context.setServletContext(new org.springframework.mock.web.MockServletContext());context.register(SecurityFixture.class,credit.config.FinkBridgeConfiguration.class);context.refresh();
   var database=context.getBean(JdbcTemplate.class);
   when(database.queryForObject(anyString(),eq(Boolean.class))).thenReturn(true);
   when(database.queryForObject(anyString(),eq(UUID.class),eq("CUSTOMER"),eq(7L))).thenReturn(party);
   when(database.queryForObject(anyString(),eq(UUID.class),eq("STAFF"),eq(7L))).thenReturn(UUID.randomUUID());
   var mvc=org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(context.getBean(FinkFinanceController.class))
    .setControllerAdvice(new credit.common.exception.GlobalExceptionHandler())
    .apply(org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity(context.getBean(org.springframework.security.web.FilterChainProxy.class))).build();
   String base="/internal/fink/credit";String decision=base+"/staff/applications/"+UUID.randomUUID()+"/decision";
   mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(base+"/customer/applications")).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isUnauthorized());
   mvc.perform(trusted("POST",base+"/customer/applications","CUSTOMER",false)).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isServiceUnavailable());
   mvc.perform(trusted("GET",base+"/customer/contracts","STAFF",false)).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isForbidden());
   mvc.perform(trusted("GET",base+"/staff/contracts","CUSTOMER",false)).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isForbidden());
   mvc.perform(trusted("POST",decision,"STAFF",false)).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isForbidden());
   mvc.perform(trusted("POST",decision,"STAFF",true)).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isServiceUnavailable());
   mvc.perform(trusted("GET",base+"/customer/contracts","CUSTOMER",false)).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk());
  }
 }
}
