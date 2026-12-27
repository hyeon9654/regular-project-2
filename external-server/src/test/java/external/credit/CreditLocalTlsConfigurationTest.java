package external.credit;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory;
import org.apache.catalina.connector.Connector;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class CreditLocalTlsConfigurationTest {
 @org.springframework.context.annotation.Configuration(proxyBeanMethods=false)
 @org.springframework.boot.autoconfigure.EnableAutoConfiguration(excludeName={"org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration","org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration","org.springframework.boot.data.redis.autoconfigure.DataRedisAutoConfiguration"})
 static class NoInfrastructure {
  @org.springframework.context.annotation.Bean org.springframework.security.core.userdetails.UserDetailsService users(){return new org.springframework.security.provisioning.InMemoryUserDetailsManager();}
 }
 MockEnvironment valid(){return new MockEnvironment().withProperty("server.address","127.0.0.1").withProperty("server.port","18443").withProperty("server.ssl.enabled","true").withProperty("server.ssl.client-auth","need").withProperty("server.ssl.bundle","local");}
 @Test void onlyLoopbackBrowserConnectorIsAdded(){var f=mock(TomcatServletWebServerFactory.class);new CreditLocalTlsConfiguration().creditBrowserListener(valid()).customize(f);var c=org.mockito.ArgumentCaptor.forClass(Connector.class);verify(f).addAdditionalConnectors(c.capture());assertEquals(8080,c.getValue().getPort());assertEquals("http",c.getValue().getScheme());assertFalse(c.getValue().getSecure());assertEquals("127.0.0.1",((org.apache.coyote.http11.Http11NioProtocol)c.getValue().getProtocolHandler()).getAddress().getHostAddress());}
 @Test void missingMutualTlsOrExternalBindIsRejected(){var config=new CreditLocalTlsConfiguration();assertThrows(IllegalStateException.class,()->config.creditBrowserListener(valid().withProperty("server.ssl.client-auth","want")));assertThrows(IllegalStateException.class,()->config.creditBrowserListener(valid().withProperty("server.address","0.0.0.0")));assertThrows(IllegalStateException.class,()->config.creditBrowserListener(valid().withProperty("server.port","8080")));}
 java.net.http.HttpClient tls(java.nio.file.Path dir,String name,boolean trust)throws Exception{
  var store=java.security.KeyStore.getInstance("PKCS12");store.load(null,null);
  if(name!=null){String key=java.nio.file.Files.readString(dir.resolve(name+".key")).replaceAll("-----[^-]+-----","").replaceAll("\\s","");var privateKey=java.security.KeyFactory.getInstance("RSA").generatePrivate(new java.security.spec.PKCS8EncodedKeySpec(java.util.Base64.getDecoder().decode(key)));try(var in=java.nio.file.Files.newInputStream(dir.resolve(name+".crt"))){store.setKeyEntry("client",privateKey,new char[0],new java.security.cert.Certificate[]{java.security.cert.CertificateFactory.getInstance("X.509").generateCertificate(in)});}}
  var km=javax.net.ssl.KeyManagerFactory.getInstance(javax.net.ssl.KeyManagerFactory.getDefaultAlgorithm());km.init(store,new char[0]);
  var ca=java.security.KeyStore.getInstance("PKCS12");ca.load(null,null);if(trust)try(var in=java.nio.file.Files.newInputStream(dir.resolve("ca.crt"))){ca.setCertificateEntry("local",java.security.cert.CertificateFactory.getInstance("X.509").generateCertificate(in));}
  var tm=javax.net.ssl.TrustManagerFactory.getInstance(javax.net.ssl.TrustManagerFactory.getDefaultAlgorithm());tm.init(ca);var ssl=javax.net.ssl.SSLContext.getInstance("TLS");ssl.init(km.getKeyManagers(),tm.getTrustManagers(),null);return java.net.http.HttpClient.newBuilder().sslContext(ssl).connectTimeout(java.time.Duration.ofSeconds(3)).build();
 }
 @Test @org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable(named="FINK_LOCAL_TLS_DIR",matches=".+")
 void actualDualListenerUsesLocalCertificates()throws Exception{
  var dir=java.nio.file.Path.of(System.getenv("FINK_LOCAL_TLS_DIR")).toRealPath();assertTrue(dir.startsWith(java.nio.file.Path.of("../credit-extension/.local").toRealPath()));
  var props=new java.util.HashMap<String,Object>();props.put("server.port","0");props.put("server.address","127.0.0.1");props.put("server.ssl.enabled","true");props.put("server.ssl.client-auth","need");props.put("server.ssl.bundle","local");props.put("credit.local-http.enabled","true");
  props.put("spring.ssl.bundle.pem.local.keystore.certificate",dir.resolve("platform-server.crt").toUri().toString());props.put("spring.ssl.bundle.pem.local.keystore.private-key",dir.resolve("platform-server.key").toUri().toString());props.put("spring.ssl.bundle.pem.local.truststore.certificate",dir.resolve("ca.crt").toUri().toString());
  try(var context=new org.springframework.boot.builder.SpringApplicationBuilder(NoInfrastructure.class,CreditIdentityIntegrationTest.Fixture.class,CreditPlatformInternalIntegrationTest.Fixture.class,external.security.SecurityConfig.class,CreditLocalTlsConfiguration.class).properties(props).run("--spring.config.name=fink-isolated-test-absent")){
   var platform=context.getBean(CreditPlatformSnapshotService.class);when(platform.read(7)).thenReturn(new CreditPlatformSnapshotService.Snapshot(7,true,"FINK_LIVE",java.time.Instant.now(),"UNKNOWN","UNKNOWN",java.util.List.of()));
   var credit=context.getBean(CreditIdentityClient.class);when(credit.finance(any(),eq(CreditIdentityClient.Operation.CONTRACTS),isNull(),isNull())).thenReturn(java.util.List.of());
   int port=((org.springframework.boot.web.server.context.WebServerApplicationContext)context).getWebServer().getPort();
   var request=java.net.http.HttpRequest.newBuilder(java.net.URI.create("https://127.0.0.1:"+port+"/internal/credit-platform/customers/7")).timeout(java.time.Duration.ofSeconds(5)).GET().build();
   assertEquals(200,tls(dir,"credit-client",true).send(request,java.net.http.HttpResponse.BodyHandlers.ofString()).statusCode());
   assertEquals(401,tls(dir,"server1",true).send(request,java.net.http.HttpResponse.BodyHandlers.ofString()).statusCode());
   assertThrows(java.io.IOException.class,()->tls(dir,null,true).send(request,java.net.http.HttpResponse.BodyHandlers.ofString()));
   assertThrows(java.io.IOException.class,()->tls(dir,"credit-client",false).send(request,java.net.http.HttpResponse.BodyHandlers.ofString()));
   var browser=java.net.http.HttpClient.newHttpClient();
   var http=java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://127.0.0.1:8080/internal/credit-platform/customers/7")).GET().build();assertEquals(401,browser.send(http,java.net.http.HttpResponse.BodyHandlers.ofString()).statusCode());
   var api=java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://127.0.0.1:8080/api/customer/credit/contracts")).header("Authorization","Bearer "+new CreditIdentityIntegrationTest().jwt("CUSTOMER",7,false)).GET().build();assertEquals(200,browser.send(api,java.net.http.HttpResponse.BodyHandlers.ofString()).statusCode());
  }
 }
}
