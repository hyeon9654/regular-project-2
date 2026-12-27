package credit.integration;
import java.util.*;
import java.time.*;
import java.nio.file.*;
import org.junit.jupiter.api.*;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.boot.ssl.*;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Actual TLS to an explicit local fake gateway. No real Fink server or SOLAPI. */
class FinkPlatformMtlsTest {
 @Test void isolatedBackchannelHttpAndFakeSms()throws Exception{
  String url=System.getenv("CREDIT_PLATFORM_TEST_URL");Assumptions.assumeTrue(url!=null,"Dedicated mock gateway not provided");var base=java.net.URI.create(url);assertEquals("127.0.0.1",base.getHost());
  var dir=Path.of(System.getenv("CREDIT_PLATFORM_TEST_DIR")).toRealPath();assertTrue(dir.startsWith(Path.of("../.local").toRealPath()));
  char[] pass=System.getenv("CREDIT_PLATFORM_TEST_PASSWORD").toCharArray();var key=java.security.KeyStore.getInstance("PKCS12");try(var in=Files.newInputStream(dir.resolve("client.p12"))){key.load(in,pass);}
  var km=javax.net.ssl.KeyManagerFactory.getInstance(javax.net.ssl.KeyManagerFactory.getDefaultAlgorithm());km.init(key,pass);var trust=java.security.KeyStore.getInstance(java.security.KeyStore.getDefaultType());trust.load(null,null);try(var in=Files.newInputStream(dir.resolve("ca.crt"))){trust.setCertificateEntry("test-ca",java.security.cert.CertificateFactory.getInstance("X.509").generateCertificate(in));}
  var tm=javax.net.ssl.TrustManagerFactory.getInstance(javax.net.ssl.TrustManagerFactory.getDefaultAlgorithm());tm.init(trust);var tls=javax.net.ssl.SSLContext.getInstance("TLS");tls.init(km.getKeyManagers(),tm.getTrustManagers(),null);
  var bundle=mock(SslBundle.class);when(bundle.createSslContext()).thenReturn(tls);var bundles=mock(SslBundles.class);when(bundles.getBundle("credit-platform-client")).thenReturn(bundle);var beans=new DefaultListableBeanFactory();beans.registerSingleton("bundles",bundles);
  var env=new MockEnvironment().withProperty("credit.platform.enabled","true").withProperty("credit.platform.sms-enabled","true").withProperty("credit.platform.url",url);
  var client=new FinkPlatformClient(env,beans.getBeanProvider(SslBundles.class));UUID party=UUID.randomUUID();var jdbc=mock(JdbcTemplate.class);
  when(jdbc.queryForObject(anyString(),eq(Long.class),eq(party))).thenReturn(7L);when(jdbc.queryForObject(anyString(),eq(Boolean.class),eq(party),any())).thenReturn(false);
  var reader=new FinkRestrictionReader(client,jdbc,Clock.systemUTC());assertEquals("ACTIVE",new FinkPlatformBoundary(reader,Clock.systemUTC()).requireDrawEligibility(party,9).accountState());
  when(jdbc.queryForObject(anyString(),eq(Long.class),eq(party))).thenReturn(8L);assertThrows(credit.workflow.WorkflowFailure.class,()->new FinkPlatformBoundary(reader,Clock.systemUTC()).requireDrawEligibility(party,9));
  when(jdbc.queryForObject(anyString(),eq(Long.class),eq(party))).thenReturn(9L);assertThrows(credit.workflow.WorkflowFailure.class,()->reader.read(party,9));
  client.sms(7,party,UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),"654321");
  when(bundle.createSslContext()).thenReturn(javax.net.ssl.SSLContext.getDefault());assertThrows(credit.workflow.WorkflowFailure.class,()->client.snapshot(7));
 }
}
