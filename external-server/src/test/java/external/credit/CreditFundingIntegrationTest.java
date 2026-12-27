package external.credit;
import java.util.*;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.Authentication;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;

/** Unit boundary fixtures plus opt-in three-service mTLS/private-PostgreSQL integration. */
class CreditFundingIntegrationTest {
 static final byte[] JWT_KEY=new byte[48];static{new java.security.SecureRandom().nextBytes(JWT_KEY);}
 static List<Map<String,Object>> cases(){return tools.jackson.databind.json.JsonMapper.builder().build().readValue(System.getenv("FINK_LIVE_CASES"),List.class);}
 @org.springframework.context.annotation.Configuration(proxyBeanMethods=false)
 @org.springframework.boot.autoconfigure.EnableAutoConfiguration(excludeName={"org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration","org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration","org.springframework.boot.data.redis.autoconfigure.DataRedisAutoConfiguration"})
 @org.springframework.context.annotation.Import({external.security.SecurityConfig.class,CreditIdentityController.class,CreditIdentityClient.class,CreditFundingClient.class,CreditFundingService.class,CreditFundingController.class,CreditPlatformSnapshotController.class,CreditPlatformInternalController.class})
 static class LiveFixture {
  @org.springframework.context.annotation.Bean tools.jackson.databind.json.JsonMapper json(){return tools.jackson.databind.json.JsonMapper.builder().build();}
  @org.springframework.context.annotation.Bean external.security.SecurityErrorHandler errors(tools.jackson.databind.json.JsonMapper j){return new external.security.SecurityErrorHandler(j);}
  @org.springframework.context.annotation.Bean org.springframework.security.oauth2.jwt.JwtDecoder decoder(){return org.springframework.security.oauth2.jwt.NimbusJwtDecoder.withSecretKey(new javax.crypto.spec.SecretKeySpec(JWT_KEY,"HmacSHA256")).macAlgorithm(org.springframework.security.oauth2.jose.jws.MacAlgorithm.HS256).build();}
  @org.springframework.context.annotation.Bean org.springframework.security.core.userdetails.UserDetailsService noTestPasswords(){return new org.springframework.security.provisioning.InMemoryUserDetailsManager();}
  // DB1 copies go to the private DB1 made by test_bank_boundary.py, with the original init2.sql table definitions.
  private final org.springframework.jdbc.datasource.DriverManagerDataSource db1=new org.springframework.jdbc.datasource.DriverManagerDataSource(System.getenv("FINK_LIVE_DB1_URL"),"fink_service_app",System.getenv("FINK_LIVE_DB1_PASSWORD"));
  @org.springframework.context.annotation.Bean org.springframework.transaction.PlatformTransactionManager db1Transactions(){return new org.springframework.jdbc.datasource.DataSourceTransactionManager(db1);}
  @org.springframework.context.annotation.Bean external.transfer.LedgerCopyBatchStore copies(){return new external.transfer.LedgerCopyBatchStore(new org.springframework.jdbc.core.JdbcTemplate(db1));}
  @org.springframework.context.annotation.Bean external.auth.DemoAccount demo(){return new external.auth.DemoAccount("EXPLICIT-TEST-DEMO","");}
  @org.springframework.context.annotation.Bean external.employee.EmployeeRepository employees(){var e=mock(external.employee.EmployeeEntity.class);when(e.getEmployeeNo()).thenReturn("EXPLICIT-REAL-EMPLOYEE-FIXTURE");var r=mock(external.employee.EmployeeRepository.class);when(r.findById(anyLong())).thenReturn(Optional.of(e));return r;}
  @org.springframework.context.annotation.Bean external.employee.RoleRepository roles(){var repo=mock(external.employee.RoleRepository.class);var leader=mock(external.employee.RoleEntity.class);when(leader.getRole()).thenReturn("팀장");when(leader.isLeader()).thenReturn(true);var member=mock(external.employee.RoleEntity.class);when(member.getRole()).thenReturn("사원");when(repo.findNowRole(eq(8L),any())).thenReturn(Optional.of(leader));when(repo.findNowRole(eq(9L),any())).thenReturn(Optional.of(member));return repo;}
  @org.springframework.context.annotation.Bean CreditPlatformSnapshotService snapshot(CreditFundingClient bank,org.springframework.core.env.Environment env){
   var queue=mock(external.queue.LedgerQueue.class);when(queue.ask(eq(external.queue.QueueTypes.FIND_PROFILE),anyLong(),isNull(),eq(external.member.dto.MyInfoResponse.class))).thenAnswer(a->new external.member.dto.MyInfoResponse("ISOLATED-"+a.getArgument(1),"Isolated fixture","TEST-CONTACT","", "",1));
   var ledger=mock(external.transfer.LedgerClient.class);when(ledger.accounts(anyLong())).thenAnswer(a->{long subject=a.getArgument(0);return cases().stream().filter(r->((Number)r.get("member")).longValue()==subject).map(r->new external.account.dto.AccountSummary(((Number)r.get("account")).longValue(),"ISOLATED-ACCOUNT",false)).toList();});
   var incidents=mock(external.incident.IncidentRepository.class);when(incidents.creditRestrictions(anyLong())).thenAnswer(a->{long subject=a.getArgument(0);var rows=cases().stream().filter(r->((Number)r.get("member")).longValue()==subject).toList();var summary=mock(external.incident.IncidentRepository.CreditRestrictionSummary.class);when(summary.getOwnedAccountCount()).thenReturn((long)rows.size());when(summary.getOwnedAccountIds()).thenReturn(rows.stream().map(r->r.get("account").toString()).sorted().collect(java.util.stream.Collectors.joining(",")));when(summary.getMissingStageCount()).thenReturn(0L);when(summary.getUnresolvedCount()).thenReturn(0L);when(summary.getPendingCount()).thenReturn(0L);return summary;});
   var s=new CreditPlatformSnapshotService(Optional.of(ledger),Optional.of(queue),Optional.of(incidents));s.funding(bank);s.environment(env);return s;
  }
 }
 static String token(String role,long subject){var encoder=new org.springframework.security.oauth2.jwt.NimbusJwtEncoder(new com.nimbusds.jose.jwk.source.ImmutableSecret<>(new javax.crypto.spec.SecretKeySpec(JWT_KEY,"HmacSHA256")));return encoder.encode(org.springframework.security.oauth2.jwt.JwtEncoderParameters.from(org.springframework.security.oauth2.jwt.JwsHeader.with(org.springframework.security.oauth2.jose.jws.MacAlgorithm.HS256).build(),org.springframework.security.oauth2.jwt.JwtClaimsSet.builder().subject(Long.toString(subject)).claim("role",role).issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(600)).build())).getTokenValue();}
 @Test @org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable(named="FINK_LIVE_CREDIT_URL",matches="jdbc:postgresql://127.0.0.1:[0-9]+/fink_credit_dev")
 void actualFullFinanceStackWhenProvided()throws Exception{
  var root=java.nio.file.Path.of("..").toRealPath();var tls=java.nio.file.Path.of(System.getenv("FINK_CREDIT_BANK_TLS_DIR")).toRealPath();assertTrue(tls.startsWith(root.resolve("credit-extension/.local")));
  int creditPort;try(var probe=new java.net.ServerSocket(0,0,java.net.InetAddress.getLoopbackAddress())){creditPort=probe.getLocalPort();}
  var properties=new LinkedHashMap<String,Object>();properties.put("credit.identity.enabled","true");properties.put("credit.identity.url","https://127.0.0.1:"+creditPort);properties.put("credit.funding.enabled","true");properties.put("internal.url",System.getenv("FINK_BANK_CLIENT_URL"));properties.put("credit.platform.enabled","true");properties.put("credit.platform.contact-key-base64",Base64.getEncoder().encodeToString(JWT_KEY));properties.put("server.address","127.0.0.1");properties.put("server.port","0");properties.put("server.ssl.enabled","true");properties.put("server.ssl.client-auth","need");properties.put("server.ssl.bundle","fixture-server");
  for(String[] pair:new String[][]{{"keystore.certificate","server.crt"},{"keystore.private-key","server.key"},{"truststore.certificate","ca.crt"}})properties.put("spring.ssl.bundle.pem.fixture-server."+pair[0],tls.resolve(pair[1]).toUri().toString());
  for(String[] pair:new String[][]{{"keystore.certificate","client.crt"},{"keystore.private-key","client.key"},{"truststore.certificate","ca.crt"}})properties.put("spring.ssl.bundle.pem.internal."+pair[0],tls.resolve(pair[1]).toUri().toString());
  properties.put("credit.local-http.enabled","true");
  try(var context=new org.springframework.boot.builder.SpringApplicationBuilder(LiveFixture.class,CreditLocalTlsConfiguration.class).properties(properties).run("--spring.config.name=fink-isolated-test-absent")){
   int s1=((org.springframework.boot.web.server.context.WebServerApplicationContext)context).getWebServer().getPort();
   var env=new HashMap<>(System.getenv());env.put("CREDIT_ANALYSIS_TRANSPORT","direct-local");env.put("CREDIT_DB_URL",System.getenv("FINK_LIVE_CREDIT_URL"));env.put("CREDIT_DB_PORT",java.net.URI.create(System.getenv("FINK_LIVE_CREDIT_URL").substring(5)).getPort()+"");env.put("CREDIT_DB_PASSWORD",System.getenv("FINK_LIVE_CREDIT_APP_PASSWORD"));env.put("CREDIT_INFRASTRUCTURE_ENABLED","true");env.put("CREDIT_DB_ENABLED","true");env.put("CREDIT_REDIS_ENABLED","false");env.put("CREDIT_MIGRATIONS_ENABLED","false");env.put("FINK_LIVE_SERVER1_URL","https://127.0.0.1:"+s1);env.put("FINK_LIVE_CREDIT_HTTP","https://127.0.0.1:"+creditPort);
   var tokens=new LinkedHashMap<String,String>();for(var r:cases())tokens.put(r.get("member").toString(),token("CUSTOMER",((Number)r.get("member")).longValue()));tokens.put("leader",token("STAFF",8));tokens.put("staff",token("STAFF",9));env.put("FINK_LIVE_JWTS",tools.jackson.databind.json.JsonMapper.builder().build().writeValueAsString(tokens));
   var args=new ArrayList<String>(List.of(System.getenv("JAVA_HOME")+"/bin/java.exe","-jar",root.resolve("credit-extension/credit-api/build/libs/credit-api-0.0.1-SNAPSHOT.jar").toString(),"--spring.profiles.active=fink-bridge","--credit.bridge.enabled=true","--credit.bridge.approval-enabled=true","--credit.bridge.recommendation-cap=1000000","--credit.bridge.recommendation-rate=0.06","--credit.funding.enabled=true","--credit.platform.enabled=true","--credit.platform.url=https://127.0.0.1:"+s1,"--server.port="+creditPort,"--server.ssl.enabled=true","--server.ssl.client-auth=need","--server.ssl.bundle=fixture-server"));
   for(String[] pair:new String[][]{{"keystore.certificate","server.crt"},{"keystore.private-key","server.key"},{"truststore.certificate","ca.crt"}})args.add("--spring.ssl.bundle.pem.fixture-server."+pair[0]+"="+tls.resolve(pair[1]).toUri());
   for(String[] pair:new String[][]{{"keystore.certificate","credit-client.crt"},{"keystore.private-key","credit-client.key"},{"truststore.certificate","ca.crt"}})args.add("--spring.ssl.bundle.pem.credit-platform-client."+pair[0]+"="+tls.resolve(pair[1]).toUri());
   for(String phase:List.of("beforeRestart","afterRestart")){
    var app=new ProcessBuilder(args).directory(root.resolve("credit-extension/credit-api").toFile());app.environment().putAll(env);app.redirectErrorStream(true).redirectOutput(tls.resolve("credit-live-"+phase+".log").toFile());var process=app.start();
    try{
     var test=new ProcessBuilder(root.resolve("credit-extension/credit-api/gradlew.bat").toString(),"--gradle-user-home",root.resolve("credit-extension/.cache/gradle").toString(),"--no-daemon","--offline","test","--tests","credit.integration.FinkLiveEndToEndTest."+phase).directory(root.resolve("credit-extension/credit-api").toFile());test.environment().putAll(env);test.redirectErrorStream(true).redirectOutput(tls.resolve("credit-live-test-"+phase+".log").toFile());var child=test.start();
     try{assertTrue(child.waitFor(130,java.util.concurrent.TimeUnit.SECONDS));assertEquals(0,child.exitValue(),"Inspect ignored credit-live-test log");java.nio.file.Files.copy(root.resolve("credit-extension/credit-api/build/test-results/test/TEST-credit.integration.FinkLiveEndToEndTest.xml"),tls.resolve("credit-live-"+phase+"-junit.xml"),java.nio.file.StandardCopyOption.REPLACE_EXISTING);
      var browser=java.net.http.HttpClient.newHttpClient();
      var publicRequest=java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://127.0.0.1:8080/api/customer/credit/contracts")).header("Authorization","Bearer "+tokens.values().iterator().next()).GET().build();
      assertEquals(200,browser.send(publicRequest,java.net.http.HttpResponse.BodyHandlers.ofString()).statusCode());
      var forbidden=java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://127.0.0.1:8080/internal/credit-platform/customers/7")).GET().build();
      assertEquals(401,browser.send(forbidden,java.net.http.HttpResponse.BodyHandlers.ofString()).statusCode());
     }finally{if(child.isAlive()){child.descendants().forEach(java.lang.ProcessHandle::destroy);child.destroyForcibly();}}
    }finally{if(process.isAlive()){process.destroy();if(!process.waitFor(15,java.util.concurrent.TimeUnit.SECONDS))process.destroyForcibly();}}
   }
  }
 }
 @Test @org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable(named="FINK_BANK_CLIENT_URL",matches="https://127.0.0.1:[0-9]+")
 void actualClientOverMtlsWhenIsolatedBankProvided()throws Exception{
  var directory=java.nio.file.Path.of(System.getenv("FINK_CREDIT_BANK_TLS_DIR")).toRealPath();assertTrue(directory.startsWith(java.nio.file.Path.of("../credit-extension/.local").toRealPath()));
  char[] password=System.getenv("BANK_TEST_P12_PASSWORD").toCharArray();var keys=java.security.KeyStore.getInstance("PKCS12");try(var input=java.nio.file.Files.newInputStream(directory.resolve("client.p12"))){keys.load(input,password);}
  var km=javax.net.ssl.KeyManagerFactory.getInstance(javax.net.ssl.KeyManagerFactory.getDefaultAlgorithm());km.init(keys,password);
  var trust=java.security.KeyStore.getInstance(java.security.KeyStore.getDefaultType());trust.load(null,null);try(var input=java.nio.file.Files.newInputStream(directory.resolve("ca.crt"))){trust.setCertificateEntry("isolated-bank-ca",java.security.cert.CertificateFactory.getInstance("X.509").generateCertificate(input));}
  var tm=javax.net.ssl.TrustManagerFactory.getInstance(javax.net.ssl.TrustManagerFactory.getDefaultAlgorithm());tm.init(trust);var tls=javax.net.ssl.SSLContext.getInstance("TLS");tls.init(km.getKeyManagers(),tm.getTrustManagers(),null);
  var bundle=mock(org.springframework.boot.ssl.SslBundle.class);when(bundle.createSslContext()).thenReturn(tls);var bundles=mock(org.springframework.boot.ssl.SslBundles.class);when(bundles.getBundle("internal")).thenReturn(bundle);var beans=new org.springframework.beans.factory.support.DefaultListableBeanFactory();beans.registerSingleton("tls",bundles);
  var json=tools.jackson.databind.json.JsonMapper.builder().build();var env=new org.springframework.mock.env.MockEnvironment().withProperty("credit.funding.enabled","true").withProperty("internal.url",System.getenv("FINK_BANK_CLIENT_URL"));var client=new CreditFundingClient(env,beans.getBeanProvider(org.springframework.boot.ssl.SslBundles.class),json);
  Map<String,Object> command=json.readValue(System.getenv("FINK_BANK_CLIENT_COMMAND"),Map.class);var first=client.execute(command);assertEquals(800000,((Number)first.get("balanceAfter")).longValue());assertEquals("SUCCEEDED",client.lookup(command).get("state"));
  var retry=client.execute(command);assertNotNull(retry.get("proof"));
  // Every original business field must match. A receipt proof is available only after commit.
  var original=new HashMap<>(first);var replay=new HashMap<>(retry);original.remove("proof");replay.remove("proof");assertEquals(original,replay);
  long account=Long.parseLong(((Map<?,?>)command.get("payload")).get("accountId").toString());assertEquals("ACTIVE",client.state(1,account).get("lifecycle"));assertThrows(CreditIdentityClient.Failure.class,()->client.state(2,account));
 }
 static final Map<String,Object> PAYLOAD=Map.of("operationId","11111111-1111-1111-1111-111111111111","contractId","22222222-2222-2222-2222-222222222222","partyId","33333333-3333-3333-3333-333333333333","memberId","7","accountId","70","requestNo","CF-COPY","kind","DRAW");
 static Map<String,Object> succeeded(String postedAmount,long postedAccount){
  var result=new LinkedHashMap<String,Object>(PAYLOAD);result.put("legs",List.of(Map.of("tx_no","TX-COPY","kind","CREDIT","amount",500000)));
  var account=Map.of("accountId",postedAccount,"accountNo","TEST-70","memberId",7,"createdAt","2026-12-27T09:00:00");
  var entry=Map.of("entryId",9,"txNo","TX-COPY","account",account,"entryType","입금","amount",postedAmount,"balanceAfter",800000,"memo","마이너스통장","occurredAt","2026-12-27T10:00:00.123456");
  return Map.of("state","SUCCEEDED","result",result,"posting",List.of(entry));
 }
 @Test void confirmedLookupCopiesOnlyTheMatchingBankPosting(){
  var bank=mock(CreditFundingClient.class);var copies=mock(external.transfer.LedgerCopyBatchStore.class);
  var service=new CreditFundingService(bank,mock(CreditIdentityController.class),mock(CreditIdentityClient.class),copies);var request=Map.<String,Object>of("payload",PAYLOAD);
  when(bank.lookup(request)).thenReturn(Map.of("state","NOT_FOUND"));assertEquals("NOT_FOUND",service.lookup(request).get("state"));verifyNoInteractions(copies);
  when(bank.lookup(request)).thenReturn(succeeded("500000",70));assertEquals("SUCCEEDED",service.lookup(request).get("state"));
  verify(copies).accounts(argThat(rows->rows.size()==1&&rows.get(0).accountId()==70));
  verify(copies).entries(argThat(rows->rows.size()==1&&rows.get(0).txNo().equals("TX-COPY")&&rows.get(0).amount().intValueExact()==500000));
  clearInvocations(copies);
  for(var wrong:List.of(succeeded("500001",70),succeeded("500000",71))){
   when(bank.lookup(request)).thenReturn(wrong);
   assertEquals("CREDIT_COPY_UNCONFIRMED",assertThrows(CreditIdentityClient.Failure.class,()->service.lookup(request)).code);
  }
  verifyNoInteractions(copies);
  when(bank.lookup(request)).thenReturn(succeeded("500000",70));when(copies.entries(anyList())).thenThrow(new org.springframework.dao.TransientDataAccessResourceException("fixture"));
  assertEquals(503,assertThrows(CreditIdentityClient.Failure.class,()->service.lookup(request)).status);
 }
 @Test void customerIdentityIsCheckedBeforeBankAuthentication(){
  var bank=mock(CreditFundingClient.class);var identities=mock(CreditIdentityController.class);var credit=mock(CreditIdentityClient.class);var auth=mock(Authentication.class);
  var subject=new CreditIdentityClient.Subject(7,"CUSTOMER",null,Instant.now().plusSeconds(30));var contract=UUID.randomUUID();var party=UUID.randomUUID();
  when(identities.identity(auth,"CUSTOMER")).thenReturn(subject);when(credit.resolve(subject)).thenReturn(Map.of("identityId",party.toString()));
  var service=new CreditFundingService(bank,identities,credit);
  assertThrows(CreditIdentityClient.Failure.class,()->service.authorize(auth,contract,Map.of("payload",Map.of("memberId","8","contractId",contract.toString())),"fixture-password"));verifyNoInteractions(bank);
  assertThrows(CreditIdentityClient.Failure.class,()->service.authorize(auth,contract,Map.of("payload",Map.of("memberId","7","contractId",contract.toString(),"partyId",UUID.randomUUID().toString())),"fixture-password"));verifyNoInteractions(bank);
  var operation=UUID.randomUUID();var request=Map.<String,Object>of("payload",Map.of("memberId","7","contractId",contract.toString(),"partyId",party.toString(),"operationId",operation.toString()));when(bank.authorize(anyMap())).thenReturn(Map.of("status","AUTHORIZED"));
  assertEquals("AUTHORIZED",service.authorize(auth,contract,request,"fixture-password").get("status"));verify(credit).finance(subject,CreditIdentityClient.Operation.CONTRACT,contract,null);verify(bank).authorize(argThat(body->body.get("request")==request&&body.get("password").equals("fixture-password")));
  verify(credit).finance(subject,CreditIdentityClient.Operation.FUNDING_AUTHORIZED,operation,null);
 }
}
