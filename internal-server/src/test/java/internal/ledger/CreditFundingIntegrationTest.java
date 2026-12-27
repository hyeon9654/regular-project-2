package internal.ledger;
import internal.ledger.dto.*;
import internal.account.CreditAccountStateRepository;
import java.util.*;
import java.nio.charset.StandardCharsets;
import java.math.BigDecimal;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.*;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.core.env.Environment;
import static org.junit.jupiter.api.Assertions.*;

/** Actual Spring/JPA/JDBC/PostgreSQL bank transactions. Authentication receipts are explicit fixtures.
 * No real Redis/PIN verification. Opt-in full-stack method also verifies actual credit-side posting and restart. */
@EnabledIfEnvironmentVariable(named="FINK_CREDIT_BANK_TEST_URL",matches="jdbc:postgresql://127.0.0.1:[0-9]+/fink_bank_isolated_[a-f0-9]{32}")
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,classes={LedgerTestConfiguration.class,CreditFundingIntegrationTest.Beans.class},properties={"spring.jpa.hibernate.ddl-auto=none","spring.sql.init.mode=never"})
class CreditFundingIntegrationTest {
 @TestConfiguration @org.springframework.context.annotation.Import(internal.security.SecurityConfig.class) static class Beans {
  @Bean LedgerRequestStore requestStore(JdbcTemplate j){return new JdbcLedgerRequestStore(j);}
  @Bean @org.springframework.context.annotation.Primary LedgerAccountAuthentication explicitAuthenticationFixture(){return org.mockito.Mockito.mock(LedgerAccountAuthentication.class);}
  @Bean LedgerDepositVerifier depositFixture(){return (reference,member,account,amount)->reference!=null&&reference.startsWith("legacy-approved-")&&member==1L&&amount.signum()>0?"TEST_APPROVED":null;}
  @Bean CreditFundingApprovalRepository approvals(JdbcTemplate j){return new CreditFundingApprovalRepository(j);}
  @Bean CreditAccountStateRepository states(JdbcTemplate j){return new CreditAccountStateRepository(j);}
  @Bean CreditFundingService funding(CreditFundingApprovalRepository r,LedgerService l,LedgerAccountAuthentication a,CreditAccountStateRepository s,Environment e){return new CreditFundingService(r,l,a,s,e);}
  @Bean CreditFundingController fundingController(CreditFundingService f){return new CreditFundingController(f);}
 }
 @DynamicPropertySource static void database(DynamicPropertyRegistry r){r.add("spring.datasource.url",()->System.getenv("FINK_CREDIT_BANK_TEST_URL"));r.add("spring.datasource.username",()->"fink_ledger_app");r.add("spring.datasource.password",()->System.getenv("FINK_CREDIT_BANK_APP_PASSWORD"));r.add("fink.ledger.credit.enabled",()->"true");r.add("fink.ledger.credit.auth-key-base64",()->System.getenv("FINK_CREDIT_BANK_AUTH_KEY"));r.add("fink.ledger.credit.auth-key-id",()->"auth-test");r.add("server.address",()->"127.0.0.1");r.add("server.ssl.enabled",()->"true");r.add("server.ssl.client-auth",()->"need");r.add("server.ssl.bundle",()->"bank-test");for(String[] pair:new String[][]{{"keystore.certificate","server.crt"},{"keystore.private-key","server.key"},{"truststore.certificate","ca.crt"}})r.add("spring.ssl.bundle.pem.bank-test."+pair[0],()->java.nio.file.Path.of(System.getenv("FINK_CREDIT_BANK_TLS_DIR"),pair[1]).toUri().toString());}
 @org.springframework.boot.test.web.server.LocalServerPort int port;
 @Autowired CreditFundingService funding;@Autowired CreditFundingApprovalRepository approvals;@Autowired LedgerService legacy;
 JdbcTemplate admin;long account;UUID credential,contract=UUID.randomUUID(),party=UUID.randomUUID(),conditions=UUID.randomUUID();
 static byte[] mac(String key,String text)throws Exception{var m=Mac.getInstance("HmacSHA256");m.init(new SecretKeySpec(Base64.getDecoder().decode(System.getenv(key)),"HmacSHA256"));return m.doFinal(text.getBytes(StandardCharsets.UTF_8));}
 @BeforeEach void fixture(){String url=System.getenv("FINK_CREDIT_BANK_TEST_URL");assertFalse(url.contains(":15432/"));admin=new JdbcTemplate(new DriverManagerDataSource(url,"credit_owner",System.getenv("FINK_CREDIT_BANK_ADMIN_PASSWORD")));account=admin.queryForObject("INSERT INTO public.account(member_id,password_hash,request_id) VALUES(1,'explicit-auth-fixture',?) RETURNING account_id",Long.class,UUID.randomUUID().toString());admin.update("UPDATE public.account SET account_no='110-'||account_id::text WHERE account_id=?",account);credential=admin.queryForObject("SELECT credential_version FROM public.credit_account_lifecycle WHERE account_id=?",UUID.class,account);admin.update("INSERT INTO public.ledger(tx_no,account_id,entry_type,amount,balance_after,created_at) VALUES(?,?,'입금',300000,300000,clock_timestamp())","SEED"+UUID.randomUUID().toString().replace("-","").substring(0,20),account);}
 CreditFundingRequest request(String kind,String amount)throws Exception{return request(kind,amount,"0","");}
 CreditFundingRequest request(String kind,String amount,String borrow,String mandate)throws Exception{
  var p=new LinkedHashMap<String,String>();String op=UUID.randomUUID().toString();
  String[] keys={"operationId","contractId","partyId","memberId","accountId","requestNo","kind","amount","overdue","normal","principal","borrowLimit","expiresEpoch","conditionsVersion","reservationVersion","observedEpoch","mandateId"};
  String[] values={op,contract.toString(),party.toString(),"1",Long.toString(account),"CF"+UUID.randomUUID().toString().replace("-","").substring(0,28),kind,amount,"0",kind.equals("AUTO_INTEREST")?amount:"0",kind.equals("GENERAL_REPAY")?amount:"0",borrow,Long.toString(java.time.Instant.now().getEpochSecond()+240),conditions.toString(),UUID.randomUUID().toString(),Long.toString(java.time.Instant.now().getEpochSecond()),mandate};
  for(int i=0;i<keys.length;i++)p.put(keys[i],values[i]);
  var r=new CreditFundingRequest(p,Base64.getEncoder().encodeToString(mac("FINK_CREDIT_BANK_SOURCE_KEY","FINK-FUNDING-V1|"+String.join("|",p.values()))),"credit-test");
  UUID id=approvals.importSource(r);long expires=Long.parseLong(p.get("expiresEpoch"))-1;
  if(!kind.equals("AUTO_INTEREST"))approvals.delegate(id,credential,expires,mac("FINK_CREDIT_BANK_AUTH_KEY","FINK-AUTH-V1|"+id+"|"+credential+"|"+expires),"auth-test");return r;
 }
 @Test void actualBankDrawRepayAndDuplicateRequest()throws Exception{
  var draw=request("DRAW","500000");var first=funding.execute(draw);assertEquals(new BigDecimal("800000"),first.balanceAfter());assertSamePosting(first,funding.execute(draw));
  assertEquals("SUCCEEDED",funding.lookup(draw).get("state"));
  var repay=funding.execute(request("GENERAL_REPAY","200000"));assertEquals(new BigDecimal("600000"),repay.balanceAfter());
  assertEquals(3,admin.queryForObject("SELECT count(*) FROM public.ledger WHERE account_id=?",Integer.class,account));assertEquals(2,admin.queryForObject("SELECT count(*) FROM public.credit_funding_leg l JOIN public.credit_funding_authorization a USING(operation_id) WHERE a.account_id=?",Integer.class,account));
 }
 @Test void responseLossLookupDoesNotRequireCurrentDelegation()throws Exception{
  var r=request("DRAW","100");var result=funding.execute(r);
  admin.update("UPDATE public.account SET password_hash='changed-after-success' WHERE account_id=?",account);
  assertEquals("SUCCEEDED",funding.lookup(r).get("state"));assertSamePosting(result,funding.execute(r));
  assertEquals(2,admin.queryForObject("SELECT count(*) FROM public.ledger WHERE account_id=?",Integer.class,account));
 }
 @Test void staleCredentialAndInsufficientBalanceDoNotPost()throws Exception{
  var stale=request("DRAW","100");admin.update("UPDATE public.account SET password_hash='changed-after-authorization' WHERE account_id=?",account);assertThrows(RuntimeException.class,()->funding.execute(stale));
  credential=admin.queryForObject("SELECT credential_version FROM public.credit_account_lifecycle WHERE account_id=?",UUID.class,account);
  var excessive=request("GENERAL_REPAY","400000");assertThrows(LedgerException.class,()->funding.execute(excessive));assertEquals(1,admin.queryForObject("SELECT count(*) FROM public.ledger WHERE account_id=?",Integer.class,account));
 }
 UUID mandate()throws Exception{
  UUID id=UUID.randomUUID();long now=java.time.Instant.now().getEpochSecond();var p=new LinkedHashMap<String,String>();
  String[] keys={"mandateId","contractId","partyId","memberId","accountId","credentialVersion","contractStartEpoch","contractEndEpoch","startsEpoch","endsEpoch","ceiling","conditionsVersion"};
  String[] values={id.toString(),contract.toString(),party.toString(),"1",Long.toString(account),credential.toString(),Long.toString(now-86400),Long.toString(now+2592000),Long.toString(now-1),Long.toString(now+2592000),"30000",conditions.toString()};
  for(int i=0;i<keys.length;i++)p.put(keys[i],values[i]);String body="FINK-INTEREST-MANDATE-V1|"+String.join("|",p.values());String hash=HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(body.getBytes(StandardCharsets.UTF_8)));
  new JdbcTemplate(new DriverManagerDataSource(System.getenv("FINK_CREDIT_BANK_TEST_URL"),"fink_ledger_app",System.getenv("FINK_CREDIT_BANK_APP_PASSWORD"))).queryForObject("SELECT public.credit_register_mandate(?::jsonb,?,?,?,?)",UUID.class,tools.jackson.databind.json.JsonMapper.builder().build().writeValueAsString(p),mac("FINK_CREDIT_BANK_SOURCE_KEY",body),"credit-test",mac("FINK_CREDIT_BANK_AUTH_KEY","FINK-MANDATE-AUTH-V1|"+hash),"auth-test");return id;
 }
 void balance(String target){var wanted=new BigDecimal(target);var before=admin.queryForObject("SELECT balance_after FROM public.ledger WHERE account_id=? ORDER BY entry_id DESC LIMIT 1",BigDecimal.class,account);if(wanted.compareTo(before)!=0)admin.update("INSERT INTO public.ledger(tx_no,account_id,entry_type,amount,balance_after,created_at) VALUES(?,?,?,?,?,clock_timestamp())","FIX"+UUID.randomUUID().toString().replace("-","").substring(0,20),account,wanted.compareTo(before)>0?"입금":"출금",wanted.subtract(before).abs(),wanted);}
 @Test void autoCashPartialAndSeparateBorrowUseRealBankLegs()throws Exception{
  for(String[] row:new String[][]{{"100000","0","70000","30000","0","1"},{"10000","0","0","10000","0","1"},{"10000","20000","0","30000","20000","2"}}){
   balance(row[0]);var r=request("AUTO_INTEREST","30000",row[1],mandate().toString());var outcome=funding.execute(r);
   assertEquals(new BigDecimal(row[2]),outcome.balanceAfter());assertEquals(new BigDecimal(row[3]),outcome.paid());assertEquals(new BigDecimal(row[4]),outcome.borrowed());assertEquals(Integer.parseInt(row[5]),outcome.legs().size());assertSamePosting(outcome,funding.execute(r));
  }
 }
 @Test void mandateRevocationBlocksNewDebitButNotSuccessfulRecovery()throws Exception{
  UUID id=mandate();var done=request("AUTO_INTEREST","30000","0",id.toString());var result=funding.execute(done);
  var app=new JdbcTemplate(new DriverManagerDataSource(System.getenv("FINK_CREDIT_BANK_TEST_URL"),"fink_ledger_app",System.getenv("FINK_CREDIT_BANK_APP_PASSWORD")));
  app.queryForObject("SELECT public.credit_revoke_mandate(?::uuid,?,?)",Object.class,id,mac("FINK_CREDIT_BANK_SOURCE_KEY","FINK-REVOKE-V1|"+id),"credit-test");
  assertSamePosting(result,funding.execute(done));assertThrows(RuntimeException.class,()->funding.execute(request("AUTO_INTEREST","30000","0",id.toString())));
 }
 @Test void frozenAccountDoesNotBorrowOrDebit()throws Exception{
  var r=request("AUTO_INTEREST","30000","20000",mandate().toString());balance("10000");
  admin.update("INSERT INTO public.restriction(restriction_id,account_id,action,created_at) VALUES((SELECT coalesce(max(restriction_id),0)+1 FROM public.restriction),?,'동결',clock_timestamp())",account);
  int before=admin.queryForObject("SELECT count(*) FROM public.ledger WHERE account_id=?",Integer.class,account);assertThrows(LedgerException.class,()->funding.execute(r));assertEquals(before,admin.queryForObject("SELECT count(*) FROM public.ledger WHERE account_id=?",Integer.class,account));
 }
 void assertSamePosting(CreditFundingResult before,CreditFundingResult after){
  var mapper=tools.jackson.databind.json.JsonMapper.builder().build();
  Map<String,Object> a=mapper.readValue(mapper.writeValueAsString(before),Map.class),b=mapper.readValue(mapper.writeValueAsString(after),Map.class);
  // All original financial/identity/ledger fields remain identical. Proof is added only after commit.
  a.remove("proof");b.remove("proof");assertEquals(a,b);
  assertNull(before.proof(),"The executing transaction cannot attest its own uncommitted result");
  assertNotNull(after.proof());assertEquals("result-test",after.proof().get("keyId"));
  String proofBody=after.proof().get("payload").toString();
  byte[] sig=Base64.getDecoder().decode(after.proof().get("signatureBase64").toString());
  assertEquals(32,sig.length);
  assertEquals(Boolean.TRUE,admin.queryForObject("SELECT public.hmac(convert_to(?,'UTF8'),secret,'sha256')=? FROM credit_bank_guard.signing_key WHERE key_id='result-test'",Boolean.class,proofBody,sig));
  Map<String,Object> signed=mapper.readValue(proofBody,Map.class);
  assertEquals(after.operationId().toString(),signed.get("operationId"));assertEquals(after.requestNo(),signed.get("requestNo"));
 }
 LedgerTransferRequest legacyRequest(String kind,String amount){var r=new LedgerTransferRequest();r.setAccountId(account);r.setAmount(new BigDecimal(amount));r.setRequestType(kind);r.setRequestNo("OLD"+UUID.randomUUID().toString().replace("-","").substring(0,24));r.setAccountPassword("1234");if(kind.equals("입금"))r.setDepositReference("legacy-approved-"+UUID.randomUUID());return r;}
 boolean race(java.util.concurrent.Callable<?> first,java.util.concurrent.Callable<?> second)throws Exception{
  var pool=java.util.concurrent.Executors.newFixedThreadPool(2);var gate=new java.util.concurrent.CountDownLatch(1);
  try{var a=pool.submit(()->{gate.await();try{first.call();return true;}catch(RuntimeException e){return false;}});var b=pool.submit(()->{gate.await();try{second.call();return true;}catch(RuntimeException e){return false;}});gate.countDown();boolean one=a.get(15,java.util.concurrent.TimeUnit.SECONDS),two=b.get(15,java.util.concurrent.TimeUnit.SECONDS);assertTrue(one||two,"At least one real transaction must commit");return one&&two;}finally{pool.shutdownNow();}
 }
 @Test void legacyWithdrawalAndCreditRepaymentCannotOverdraw()throws Exception{
  var bank=request("GENERAL_REPAY","250000");var old=legacyRequest("출금","250000");assertFalse(race(()->funding.execute(bank),()->legacy.create(1L,old)));
  assertEquals(new BigDecimal("50000"),admin.queryForObject("SELECT balance_after FROM public.ledger WHERE account_id=? ORDER BY entry_id DESC LIMIT 1",BigDecimal.class,account));
  assertEquals(2,admin.queryForObject("SELECT count(*) FROM public.ledger WHERE account_id=?",Integer.class,account));
 }
 @Test void legacyTransferAndCreditRepaymentCannotOverdraw()throws Exception{
  long payee=admin.queryForObject("INSERT INTO public.account(member_id,password_hash,request_id,account_no) VALUES(2,'recipient-fixture',?,?) RETURNING account_id",Long.class,UUID.randomUUID().toString(),"110-"+Math.abs(new java.util.Random().nextInt(100000000)));
  String number=admin.queryForObject("SELECT account_no FROM public.account WHERE account_id=?",String.class,payee);
  var positive=legacyRequest("이체","1");positive.setToAccountNo(number);legacy.create(1L,positive);
  assertEquals(new BigDecimal("1"),admin.queryForObject("SELECT balance_after FROM public.ledger WHERE account_id=? ORDER BY entry_id DESC LIMIT 1",BigDecimal.class,payee));balance("300000");
  var old=legacyRequest("이체","250000");old.setToAccountNo(number);var bank=request("GENERAL_REPAY","250000");assertFalse(race(()->funding.execute(bank),()->legacy.create(1L,old)));
  assertEquals(new BigDecimal("50000"),admin.queryForObject("SELECT balance_after FROM public.ledger WHERE account_id=? ORDER BY entry_id DESC LIMIT 1",BigDecimal.class,account));
 }
 @Test void duplicateAutoExecutionCommitsOneParentAndTwoLegs()throws Exception{
  balance("10000");var r=request("AUTO_INTEREST","30000","20000",mandate().toString());race(()->funding.execute(r),()->funding.execute(r));
  UUID id=UUID.fromString(r.payload().get("operationId"));assertEquals(1,admin.queryForObject("SELECT count(*) FROM public.credit_funding_result WHERE operation_id=?",Integer.class,id));assertEquals(2,admin.queryForObject("SELECT count(*) FROM public.credit_funding_leg WHERE operation_id=?",Integer.class,id));assertEquals("SUCCEEDED",funding.lookup(r).get("state"));
 }
 @Test void legacyDepositAndCreditDrawRetainBothPersistentRequests()throws Exception{
  var draw=request("DRAW","50000");var deposit=legacyRequest("입금","40000");
  race(()->funding.execute(draw),()->legacy.create(1L,deposit));
  // SERIALIZABLE losers retry the same persisted request; never allocate a replacement number.
  funding.execute(draw);legacy.create(1L,deposit);
  assertEquals(new BigDecimal("390000"),admin.queryForObject("SELECT balance_after FROM public.ledger WHERE account_id=? ORDER BY entry_id DESC LIMIT 1",BigDecimal.class,account));
  assertEquals(3,admin.queryForObject("SELECT count(*) FROM public.ledger WHERE account_id=?",Integer.class,account));
 }
 @Test void exclusiveFreezeTransitionConflictsWithCreditExecution()throws Exception{
  var draw=request("DRAW","50000");
  try(var c=admin.getDataSource().getConnection()){
   c.setAutoCommit(false);try(var q=c.prepareStatement("SELECT pg_advisory_xact_lock(?)")){q.setLong(1,-account);q.execute();}
   assertThrows(LedgerException.class,()->funding.execute(draw));
   try(var q=c.prepareStatement("INSERT INTO public.restriction(restriction_id,account_id,action,created_at) VALUES((SELECT coalesce(max(restriction_id),0)+1 FROM public.restriction),?,'동결',clock_timestamp())")){q.setLong(1,account);q.executeUpdate();}c.commit();
  }
  assertThrows(LedgerException.class,()->funding.execute(draw));
  assertEquals(1,admin.queryForObject("SELECT count(*) FROM public.ledger WHERE account_id=?",Integer.class,account));
 }
 java.net.http.HttpClient tlsClient(String name,boolean trusted)throws Exception{
  char[] password=System.getenv("BANK_TEST_P12_PASSWORD").toCharArray();var keys=java.security.KeyStore.getInstance("PKCS12");try(var stream=java.nio.file.Files.newInputStream(java.nio.file.Path.of(System.getenv("FINK_CREDIT_BANK_TLS_DIR"),name+".p12"))){keys.load(stream,password);}
  var managers=javax.net.ssl.KeyManagerFactory.getInstance(javax.net.ssl.KeyManagerFactory.getDefaultAlgorithm());managers.init(keys,password);
  var trust=java.security.KeyStore.getInstance(java.security.KeyStore.getDefaultType());trust.load(null,null);
  if(trusted)try(var stream=java.nio.file.Files.newInputStream(java.nio.file.Path.of(System.getenv("FINK_CREDIT_BANK_TLS_DIR"),"ca.crt"))){trust.setCertificateEntry("fixture-ca",java.security.cert.CertificateFactory.getInstance("X.509").generateCertificate(stream));}
  var factory=javax.net.ssl.TrustManagerFactory.getInstance(javax.net.ssl.TrustManagerFactory.getDefaultAlgorithm());factory.init(trust);
  var context=javax.net.ssl.SSLContext.getInstance("TLS");context.init(managers.getKeyManagers(),factory.getTrustManagers(),null);
  return java.net.http.HttpClient.newBuilder().sslContext(context).connectTimeout(java.time.Duration.ofSeconds(3)).build();
 }
 @Test void actualMtlsBankControllerChecksServiceAndServerIdentity()throws Exception{
  var r=request("DRAW","500000");String body=tools.jackson.databind.json.JsonMapper.builder().build().writeValueAsString(r);var http=java.net.http.HttpRequest.newBuilder(java.net.URI.create("https://127.0.0.1:"+port+"/internal/ledger/credit/execute")).timeout(java.time.Duration.ofSeconds(5)).header("Content-Type","application/json").POST(java.net.http.HttpRequest.BodyPublishers.ofString(body)).build();
  var wrong=tlsClient("wrong",true).send(http,java.net.http.HttpResponse.BodyHandlers.ofString());assertTrue(wrong.statusCode()==401||wrong.statusCode()==403);assertEquals(1,admin.queryForObject("SELECT count(*) FROM public.ledger WHERE account_id=?",Integer.class,account));
  assertThrows(java.io.IOException.class,()->tlsClient("client",false).send(http,java.net.http.HttpResponse.BodyHandlers.ofString()));
  var ok=tlsClient("client",true).send(http,java.net.http.HttpResponse.BodyHandlers.ofString());assertEquals(200,ok.statusCode());var json=tools.jackson.databind.json.JsonMapper.builder().build().readTree(ok.body());assertEquals(800000,json.path("balanceAfter").asInt());assertEquals(r.payload().get("operationId"),json.path("operationId").asString());
 }
 @Test void actualServerOneClientReachesBankOverMtls()throws Exception{
  var r=request("DRAW","500000");String body=tools.jackson.databind.json.JsonMapper.builder().build().writeValueAsString(r);
  var root=java.nio.file.Path.of("..").toRealPath();var command=List.of(root.resolve("external-server/gradlew.bat").toString(),"--gradle-user-home",root.resolve("credit-extension/.cache/gradle").toString(),"--no-daemon","--offline","test","--tests","external.credit.CreditFundingIntegrationTest.actualClientOverMtlsWhenIsolatedBankProvided");
  var builder=new ProcessBuilder(command).directory(root.resolve("external-server").toFile());
  for(String key:List.of("FINK_CREDIT_BANK_SOURCE_KEY","FINK_CREDIT_BANK_AUTH_KEY","FINK_CREDIT_BANK_ADMIN_PASSWORD","FINK_CREDIT_BANK_APP_PASSWORD"))builder.environment().remove(key);
  builder.environment().put("FINK_BANK_CLIENT_URL","https://127.0.0.1:"+port);builder.environment().put("FINK_BANK_CLIENT_COMMAND",body);
  builder.redirectErrorStream(true).redirectOutput(java.nio.file.Path.of(System.getenv("FINK_CREDIT_BANK_TLS_DIR"),"server-one-client.log").toFile());var child=builder.start();
  try{assertTrue(child.waitFor(130,java.util.concurrent.TimeUnit.SECONDS));assertEquals(0,child.exitValue(),"Inspect ignored server-one-client.log");}
  finally{if(child.isAlive()){child.descendants().forEach(java.lang.ProcessHandle::destroy);child.destroyForcibly();}}
  assertEquals(new BigDecimal("800000"),admin.queryForObject("SELECT balance_after FROM public.ledger WHERE account_id=? ORDER BY entry_id DESC LIMIT 1",BigDecimal.class,account));assertEquals(2,admin.queryForObject("SELECT count(*) FROM public.ledger WHERE account_id=?",Integer.class,account));
 }
 @Test void actualThreeServiceFinanceAndRestart()throws Exception{
  var cases=new ArrayList<Map<String,Object>>();
  String[] labels={"NORMAL","A","B","C","E","F","G","FROZEN","REVOKED","UNKNOWN","CLOSED","REVIEW"};
  for(int n=0;n<labels.length;n++){
   long member=1000+n;admin.update("INSERT INTO public.member(member_id) VALUES(?)",member);admin.update("INSERT INTO public.profile(member_id,version,withdrawn) VALUES(?,1,false)",member);
   long aid=admin.queryForObject("INSERT INTO public.account(member_id,password_hash,request_id) VALUES(?,'explicit-pin-fixture',?) RETURNING account_id",Long.class,member,UUID.randomUUID().toString());
   int cash=labels[n].equals("NORMAL")?300000:labels[n].equals("B")||labels[n].equals("C")?10000:100000;
   admin.update("INSERT INTO public.ledger(tx_no,account_id,entry_type,amount,balance_after,created_at) VALUES(?,?,'입금',?,?,clock_timestamp())","SEED"+UUID.randomUUID().toString().replace("-","").substring(0,20),aid,cash,cash);
   if(labels[n].equals("FROZEN"))admin.update("INSERT INTO public.restriction(restriction_id,account_id,action,created_at) VALUES((SELECT coalesce(max(restriction_id),0)+1 FROM public.restriction),?,'동결',clock_timestamp())",aid);
   if(Set.of("UNKNOWN","CLOSED").contains(labels[n]))admin.update("UPDATE public.credit_account_lifecycle SET state=? WHERE account_id=?",labels[n],aid);
   cases.add(Map.of("label",labels[n],"member",member,"account",aid));
  }
  var root=java.nio.file.Path.of("..").toRealPath();var args=List.of(root.resolve("external-server/gradlew.bat").toString(),"--gradle-user-home",root.resolve("credit-extension/.cache/gradle").toString(),"--no-daemon","--offline","test","--tests","external.credit.CreditFundingIntegrationTest.actualFullFinanceStackWhenProvided");
  var pb=new ProcessBuilder(args).directory(root.resolve("external-server").toFile());
  for(String key:List.of("FINK_CREDIT_BANK_SOURCE_KEY","FINK_CREDIT_BANK_AUTH_KEY","FINK_CREDIT_BANK_ADMIN_PASSWORD","FINK_CREDIT_BANK_APP_PASSWORD"))pb.environment().remove(key);
  pb.environment().put("FINK_BANK_CLIENT_URL","https://127.0.0.1:"+port);pb.environment().put("FINK_LIVE_CASES",tools.jackson.databind.json.JsonMapper.builder().build().writeValueAsString(cases));
  pb.redirectErrorStream(true).redirectOutput(java.nio.file.Path.of(System.getenv("FINK_CREDIT_BANK_TLS_DIR"),"full-stack-server-one.log").toFile());var child=pb.start();
  try{assertTrue(child.waitFor(300,java.util.concurrent.TimeUnit.SECONDS));assertEquals(0,child.exitValue(),"Inspect ignored full-stack-server-one.log");}finally{if(child.isAlive()){child.descendants().forEach(java.lang.ProcessHandle::destroy);child.destroyForcibly();}}
  for(var row:cases){String label=row.get("label").toString();long aid=((Number)row.get("account")).longValue();
   int expected=switch(label){case "NORMAL"->270000;case "A","E","F","G","REVIEW"->70000;case "B","C"->0;default->100000;};
   assertEquals(new BigDecimal(expected),admin.queryForObject("SELECT balance_after FROM public.ledger WHERE account_id=? ORDER BY entry_id DESC LIMIT 1",BigDecimal.class,aid),label);
   assertEquals(0,admin.queryForObject("SELECT count(*) FROM public.credit_funding_leg l JOIN public.credit_funding_authorization a USING(operation_id) JOIN public.ledger j ON j.tx_no=l.tx_no WHERE a.account_id=? AND(l.amount<>j.amount OR j.account_id<>a.account_id)",Integer.class,aid));
  }
 }
}
