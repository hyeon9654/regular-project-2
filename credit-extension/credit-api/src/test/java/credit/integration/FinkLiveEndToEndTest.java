package credit.integration;

import java.util.*;
import java.time.*;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.mock.env.MockEnvironment;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import tools.jackson.databind.json.JsonMapper;

/** Real three-service HTTPS/PG path. JWT/staff/FDS/profile and bank PIN providers are explicit fixtures.
 * OTP delivery is a DB fixture; no SMS. The coordinator actually restarts the credit JVM between methods. */
@EnabledIfEnvironmentVariable(named="FINK_LIVE_SERVER1_URL",matches="https://127.0.0.1:[0-9]+")
class FinkLiveEndToEndTest {
 final JsonMapper json=JsonMapper.builder().build();JdbcTemplate jdbc,owner;DataSourceTransactionManager manager;
 FinkPlatformClient platform;FinkBankBooking bank;FinkFundingRepository repo;FinkLiveFinanceService finance;FinkPlatformBoundary policy;
 HttpClient http;Map<String,String> tokens;List<Map<String,Object>> cases;String base;
 @BeforeEach void setup()throws Exception{
  String url=System.getenv("FINK_LIVE_CREDIT_URL");assertNotNull(url);assertFalse(url.contains(":15432/"));assertTrue(url.endsWith("/fink_credit_dev"));
  var ds=new DriverManagerDataSource(url,"fink_credit_app",System.getenv("FINK_LIVE_CREDIT_APP_PASSWORD"));jdbc=new JdbcTemplate(ds);manager=new DataSourceTransactionManager(ds);owner=new JdbcTemplate(new DriverManagerDataSource(url,"fink_credit_migrator",System.getenv("FINK_LIVE_CREDIT_MIGRATOR_PASSWORD")));
  cases=json.readValue(System.getenv("FINK_LIVE_CASES"),List.class);tokens=json.readValue(System.getenv("FINK_LIVE_JWTS"),Map.class);base=System.getenv("FINK_LIVE_SERVER1_URL");http=client("client");
  var bundle=mock(org.springframework.boot.ssl.SslBundle.class);when(bundle.createSslContext()).thenReturn(context("credit-client"));var bundles=mock(org.springframework.boot.ssl.SslBundles.class);when(bundles.getBundle("credit-platform-client")).thenReturn(bundle);var beans=new org.springframework.beans.factory.support.DefaultListableBeanFactory();beans.registerSingleton("tls",bundles);
  var env=new MockEnvironment().withProperty("credit.platform.enabled","true").withProperty("credit.platform.url",base).withProperty("credit.funding.enabled","true").withProperty("credit.funding.worker-enabled","true");
  platform=new FinkPlatformClient(env,beans.getBeanProvider(org.springframework.boot.ssl.SslBundles.class));bank=new FinkBankBooking(jdbc,manager,platform);repo=new FinkFundingRepository(jdbc);var clock=Clock.system(ZoneId.of("Asia/Seoul"));policy=new FinkPlatformBoundary(new FinkRestrictionReader(platform,jdbc,clock),clock);finance=new FinkLiveFinanceService(jdbc,manager,null,platform,bank,clock,env);
  long limit=System.nanoTime()+Duration.ofSeconds(45).toNanos();boolean ready=false;
  while(System.nanoTime()<limit){try{if(send("GET","/api/customer/credit/contracts",tokens.get(subject("NORMAL").toString()),null).statusCode()==200){ready=true;break;}}catch(Exception ignored){}Thread.sleep(200);}
  assertTrue(ready,"Private credit JVM must be reachable through server1");
 }
 javax.net.ssl.SSLContext context(String name)throws Exception{
  var path=Path.of(System.getenv("FINK_CREDIT_BANK_TLS_DIR"));char[] pw=System.getenv("BANK_TEST_P12_PASSWORD").toCharArray();var key=java.security.KeyStore.getInstance("PKCS12");try(var in=Files.newInputStream(path.resolve(name+".p12"))){key.load(in,pw);}var km=javax.net.ssl.KeyManagerFactory.getInstance(javax.net.ssl.KeyManagerFactory.getDefaultAlgorithm());km.init(key,pw);var trust=java.security.KeyStore.getInstance(java.security.KeyStore.getDefaultType());trust.load(null,null);try(var in=Files.newInputStream(path.resolve("ca.crt"))){trust.setCertificateEntry("private-ca",java.security.cert.CertificateFactory.getInstance("X.509").generateCertificate(in));}var tm=javax.net.ssl.TrustManagerFactory.getInstance(javax.net.ssl.TrustManagerFactory.getDefaultAlgorithm());tm.init(trust);var ctx=javax.net.ssl.SSLContext.getInstance("TLS");ctx.init(km.getKeyManagers(),tm.getTrustManagers(),null);return ctx;
 }
 HttpClient client(String name)throws Exception{return HttpClient.newBuilder().sslContext(context(name)).connectTimeout(Duration.ofSeconds(3)).build();}
 Map<String,Object> row(String label){return cases.stream().filter(r->r.get("label").equals(label)).findFirst().orElseThrow();}
 Long subject(String label){return ((Number)row(label).get("member")).longValue();}
 long account(String label){return ((Number)row(label).get("account")).longValue();}
 String token(String label){return tokens.get(subject(label).toString());}
 HttpResponse<String> send(String method,String path,String token,Object body)throws Exception{
  var r=HttpRequest.newBuilder(URI.create(base+path)).timeout(Duration.ofSeconds(10)).header("Authorization","Bearer "+token).header("Content-Type","application/json");
  return http.send(r.method(method,body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build(),HttpResponse.BodyHandlers.ofString());
 }
 Map<String,Object> call(String method,String path,String token,Object body)throws Exception{var response=send(method,path,token,body);assertEquals(200,response.statusCode(),path+" response "+response.body());return json.readValue(response.body(),Map.class);}
 UUID contract(String label){return jdbc.queryForObject("SELECT contract_id FROM credit.loan_contract WHERE member_id=?",UUID.class,actor(label));}
 UUID actor(String label){return jdbc.queryForObject("SELECT credit.resolve_fink_identity('CUSTOMER',?)",UUID.class,subject(label));}
 UUID activate(String label)throws Exception{
  var a=call("POST","/api/customer/credit/applications",token(label),Map.of("requestedLimit",1000000,"paymentDay",28,"accountId",account(label)));UUID aid=UUID.fromString(a.get("application_id").toString());
  var decision=Map.of("approve",true,"approvedLimit",1000000,"approvedRate",new BigDecimal("0.06"),"reason","isolated approved integration");
  assertEquals(403,send("POST","/api/staff/credit/applications/"+aid+"/decision",tokens.get("staff"),decision).statusCode());
  var approved=call("POST","/api/staff/credit/applications/"+aid+"/decision",tokens.get("leader"),decision);UUID cv=UUID.fromString(approved.get("conditions_version").toString());
  var detail=call("GET","/api/customer/credit/applications/"+aid,token(label),null);UUID cid=UUID.fromString(detail.get("pending_contract_id").toString());
  call("POST","/api/customer/credit/applications/"+aid+"/consents",token(label),Map.of("conditionsVersion",cv,"termsVersion","FINK-EDU-CREDIT-2026-01","agree",true));
  UUID challenge=UUID.randomUUID();var snap=call("GET","/api/customer/credit/platform",token(label),null);String contact=snap.get("contactVersion").toString();
  jdbc.queryForObject("SELECT challenge_id FROM credit.fink_issue_otp(?::uuid,?::uuid,?::uuid,?,clock_timestamp()+interval '20 seconds')",UUID.class,actor(label),aid,challenge,"a".repeat(64));
  jdbc.queryForObject("SELECT credit.fink_bind_otp_contact(?::uuid,?::uuid,?,clock_timestamp()+interval '20 seconds')",Object.class,actor(label),challenge,contact);
  jdbc.queryForObject("SELECT credit.fink_otp_delivery(?::uuid,'SENT')",Object.class,challenge);
  assertEquals("VERIFIED",jdbc.queryForObject("SELECT credit.fink_verify_otp(?::uuid,?::uuid,?::uuid,?,clock_timestamp()+interval '20 seconds',false)",String.class,actor(label),aid,challenge,"a".repeat(64)));
  assertEquals("ACTIVE",call("POST","/api/customer/credit/contracts/"+cid+"/activate",token(label),Map.of("challengeId",challenge,"conditionsVersion",cv)).get("status"));
  assertEquals("OTP_USED",jdbc.queryForObject("SELECT credit.fink_verify_otp(?::uuid,?::uuid,?::uuid,NULL,clock_timestamp()+interval '20 seconds',true)",String.class,actor(label),aid,challenge));
  assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM credit.customer_account WHERE member_id=?",Integer.class,actor(label)));return cid;
 }
 UUID money(String label,String kind,int amount,String key)throws Exception{
  UUID cid=contract(label);var result=call("POST","/api/customer/credit/contracts/"+cid+(kind.equals("DRAW")?"/drawdowns":"/payments"),token(label),Map.of("amount",amount,"requestKey",key));var intent=(Map<?,?>)result.get("intent");UUID id=UUID.fromString(intent.get("intent_id").toString());
  if(intent.get("state").equals("PREPARED"))call("POST","/api/customer/credit/contracts/"+cid+"/funding-authorizations",token(label),Map.of("request",result.get("command"),"password","1234"));return id;
 }
 FinkFundingWorker worker(){return new FinkFundingWorker(repo,bank,bank.booking(),i->{if(i.kind().equals("DRAW"))policy.requireDrawEligibility(i.party(),i.account());else policy.requireRepaymentFunds(i.party(),i.account());});}
 void complete(){for(int i=0;i<3;i++)worker().runOnce();}
 void invoice(String label,int normal,int overdue){owner.update("INSERT INTO credit.interest_invoice(contract_id,due_date,period_start,period_end,normal_accrued,overdue_accrued,normal_carry_in,overdue_carry_in,normal_due,overdue_due,normal_carry_out,overdue_carry_out,collection_state) SELECT ?,d,d-1,d,?,?,0,0,?,?,0,0,'READY' FROM(SELECT (clock_timestamp() AT TIME ZONE 'Asia/Seoul')::date d)x",contract(label),normal,overdue,normal,overdue);}
 UUID mandate(String label,boolean borrow)throws Exception{var id=UUID.randomUUID();call("POST","/api/customer/credit/contracts/"+contract(label)+"/mandates",token(label),Map.of("mandateId",id,"ceiling",30000,"password","1234"));if(borrow)call("POST","/api/customer/credit/contracts/"+contract(label)+"/interest-credit-consent",token(label),Map.of("agree",true));return id;}
 UUID auto(String label,String key){return (UUID)((Map<?,?>)finance.prepareFor(actor(label),contract(label),"AUTO_INTEREST",BigDecimal.ZERO,key,Instant.now().plusSeconds(20)).get("intent")).get("intent_id");}
 void principal(String label,int amount){assertEquals(0,new BigDecimal(amount).compareTo(jdbc.queryForObject("SELECT used_principal FROM credit.loan_contract WHERE contract_id=?",BigDecimal.class,contract(label))));}
 void unpaid(String label,int amount){assertEquals(0,new BigDecimal(amount).compareTo(jdbc.queryForObject("SELECT coalesce(sum(normal_unpaid+overdue_unpaid),0) FROM credit.invoice_balance WHERE contract_id=?",BigDecimal.class,contract(label))));}
 void state(UUID iid,String expected){assertEquals(expected,jdbc.queryForObject("SELECT state FROM credit.fink_funding_intent WHERE intent_id=?",String.class,iid));}
 @Test void beforeRestart()throws Exception{
  activate("NORMAL");UUID first=money("NORMAL","DRAW",500000,"live-draw");complete();principal("NORMAL",500000);
  assertEquals(800000,((Number)((Map<?,?>)platform.fundingLookup(bank.command(first)).get("result")).get("balanceAfter")).intValue());
  var analysisRequest=Map.of("asOf",LocalDate.now(ZoneId.of("Asia/Seoul")).toString(),"requestKey","fink-analysis-real-source");
  var analysis=call("POST","/api/customer/credit/contracts/"+contract("NORMAL")+"/analyses",token("NORMAL"),analysisRequest);
  assertEquals("SUCCEEDED",analysis.get("status"));assertNull(analysis.get("error_code"));
  var modelResult=(Map<?,?>)analysis.get("result");assertEquals("INSUFFICIENT",modelResult.get("band"));assertNull(modelResult.get("score"));assertNotNull(modelResult.get("model_version"));
  UUID job=UUID.fromString(analysis.get("job_id").toString());
  assertEquals(job.toString(),call("POST","/api/customer/credit/contracts/"+contract("NORMAL")+"/analyses",token("NORMAL"),analysisRequest).get("job_id"));
  assertEquals(403,send("GET","/api/customer/credit/analyses/"+job,token("A"),null).statusCode());
  UUID repay=money("NORMAL","GENERAL_REPAY",200000,"live-repay");complete();principal("NORMAL",300000);
  assertEquals(700000,jdbc.queryForObject("SELECT agreed_limit-used_principal FROM credit.loan_contract WHERE contract_id=?",Integer.class,contract("NORMAL")));
  assertEquals(600000,((Number)((Map<?,?>)platform.fundingLookup(bank.command(repay)).get("result")).get("balanceAfter")).intValue());
  assertEquals(200,send("GET","/api/staff/credit/contracts/"+contract("NORMAL"),tokens.get("staff"),null).statusCode());
  for(String section:List.of("invoices","payments","transactions","rates","extensions"))assertEquals(200,send("GET","/api/staff/credit/contracts/"+contract("NORMAL")+"/"+section,tokens.get("leader"),null).statusCode());
  assertEquals(403,send("GET","/api/staff/credit/contracts/"+contract("NORMAL"),token("NORMAL"),null).statusCode());
  assertEquals(first,money("NORMAL","DRAW",500000,"live-draw"));complete();principal("NORMAL",300000);
  invoice("NORMAL",20000,10000);UUID priority=money("NORMAL","GENERAL_REPAY",100000,"live-priority");complete();principal("NORMAL",230000);unpaid("NORMAL",0);
  assertEquals(70000,jdbc.queryForObject("SELECT principal_paid FROM credit.fink_booking WHERE intent_id=?",Integer.class,priority));
  assertEquals(404,send("GET","/api/customer/credit/contracts/"+contract("NORMAL"),token("A"),null).statusCode());
  for(String label:List.of("A","B","C")){activate(label);invoice(label,30000,0);mandate(label,label.equals("C"));UUID id=auto(label,"auto-abc");complete();principal(label,label.equals("C")?20000:0);unpaid(label,label.equals("B")?20000:0);state(id,"RECONCILED");}
  for(String label:List.of("FROZEN","UNKNOWN","CLOSED")){var r=send("POST","/api/customer/credit/applications",token(label),Map.of("requestedLimit",1000000,"paymentDay",28,"accountId",account(label)));assertNotEquals(200,r.statusCode());}
  activate("REVOKED");invoice("REVOKED",30000,0);UUID revoked=mandate("REVOKED",false);call("POST","/api/customer/credit/contracts/"+contract("REVOKED")+"/mandates/"+revoked+"/revoke",token("REVOKED"),null);assertThrows(RuntimeException.class,()->auto("REVOKED","after-revoke"));
  activate("E");invoice("E",30000,0);mandate("E",false);UUID e=auto("E","bank-success-local-failure");
  owner.execute("CREATE FUNCTION credit.fail_live_booking_test() RETURNS trigger LANGUAGE plpgsql AS $$BEGIN IF OLD.contract_id='"+contract("E")+"'::uuid THEN RAISE EXCEPTION 'CREDIT_TEST_LOCAL_FAILURE';END IF;RETURN NEW;END $$;CREATE TRIGGER zzzz_fail_live_booking_test BEFORE UPDATE ON credit.loan_contract FOR EACH ROW EXECUTE FUNCTION credit.fail_live_booking_test()");
  worker().runOnce();state(e,"REMOTE_CONFIRMED");assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM credit.fink_booking WHERE intent_id=?",Integer.class,e));
  owner.execute("DROP TRIGGER zzzz_fail_live_booking_test ON credit.loan_contract;DROP FUNCTION credit.fail_live_booking_test()");complete();unpaid("E",0);
  activate("F");invoice("F",30000,0);mandate("F",false);credit.workflow.FinanceJobs.forFink(finance).tick();
  UUID f=jdbc.queryForObject("SELECT intent_id FROM credit.fink_funding_intent WHERE contract_id=? AND kind='AUTO_INTEREST'",UUID.class,contract("F"));
  FinkFundingWorker.Bank lose=new FinkFundingWorker.Bank(){public FinkFundingWorker.Posting lookup(FinkFundingWorker.Intent i){return bank.lookup(i);}public FinkFundingWorker.Posting submit(FinkFundingWorker.Intent i){var r=bank.submit(i);if(i.id().equals(f))throw FinkFundingWorker.unavailable();return r;}};
  new FinkFundingWorker(repo,lose,bank.booking(),i->policy.requireRepaymentFunds(i.party(),i.account())).runOnce();state(f,"REMOTE_UNKNOWN");unpaid("F",30000);
 }
 @Test void afterRestart()throws Exception{
  UUID f=jdbc.queryForObject("SELECT intent_id FROM credit.fink_funding_intent WHERE contract_id=? AND kind='AUTO_INTEREST'",UUID.class,contract("F"));complete();state(f,"RECONCILED");unpaid("F",0);principal("F",0);credit.workflow.FinanceJobs.forFink(finance).tick();complete();assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM credit.fink_booking WHERE contract_id=?",Integer.class,contract("F")));
  activate("G");invoice("G",30000,0);mandate("G",false);
  var pool=java.util.concurrent.Executors.newFixedThreadPool(2);var gate=new java.util.concurrent.CountDownLatch(1);
  try{var a=pool.submit(()->{gate.await();try{auto("G","race-auto");return true;}catch(org.springframework.dao.DataAccessException e){assertEquals("CREDIT_PAYMENT_PENDING",FinkLiveFinanceService.sqlCode(e));return false;}});
   var b=pool.submit(()->{gate.await();var r=send("POST","/api/customer/credit/contracts/"+contract("G")+"/payments",token("G"),Map.of("amount",10000,"requestKey","race-manual"));if(r.statusCode()==409)return false;assertEquals(200,r.statusCode(),r.body());money("G","GENERAL_REPAY",10000,"race-manual");return true;});
   gate.countDown();boolean auto=a.get(),manual=b.get();assertTrue(auto^manual,"One shared debt reservation wins");assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM credit.fink_funding_reservation WHERE contract_id=? AND status='HELD'",Integer.class,contract("G")));complete();if(manual){auto("G","race-auto");complete();}unpaid("G",0);principal("G",0);
  }finally{pool.shutdownNow();}
  assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM credit.invoice_balance WHERE normal_unpaid<0 OR overdue_unpaid<0",Integer.class));
  assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM credit.loan_contract WHERE used_principal<0 OR used_principal>agreed_limit",Integer.class));
  assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM credit.fink_booking b JOIN credit.fink_funding_reservation r USING(intent_id) WHERE b.state='SUCCEEDED' AND r.status<>'CONSUMED'",Integer.class));
  // Existing extension workflow, using real member/staff bridge and explicit OTP-delivery fixture.
  var e=call("POST","/api/customer/credit/contracts/"+contract("C")+"/extensions",token("C"),null);UUID eid=UUID.fromString(e.get("extension_id").toString());
  var approved=call("POST","/api/staff/credit/extensions/"+eid+"/decision",tokens.get("leader"),Map.of("approve",true,"annualRate",new BigDecimal("0.05"),"reason","isolated extension approval"));UUID cv=UUID.fromString(approved.get("conditions_version").toString());
  call("POST","/api/customer/credit/extensions/"+eid+"/consents",token("C"),Map.of("agree",true,"conditionsVersion",cv));
  assertEquals(503,send("POST","/api/customer/credit/extensions/"+eid+"/otp/challenges",token("C"),null).statusCode(),"Real SMS remains disabled");
  UUID challenge=UUID.randomUUID();String snapshot=json.writeValueAsString(call("GET","/api/customer/credit/platform",token("C"),null));
  jdbc.queryForObject("SELECT credit.issue_live_extension_otp(?::uuid,?::uuid,?::uuid,?,?::jsonb,clock_timestamp()+interval '20 seconds')",java.sql.Timestamp.class,actor("C"),eid,challenge,"b".repeat(64),snapshot);
  jdbc.queryForObject("SELECT credit.live_extension_delivery(?::uuid,'SENT')",Object.class,challenge);
  assertEquals("VERIFIED",jdbc.queryForObject("SELECT credit.verify_live_extension_otp(?::uuid,?::uuid,?::uuid,?,?::jsonb,clock_timestamp()+interval '20 seconds')",String.class,actor("C"),eid,challenge,"b".repeat(64),snapshot));
  assertEquals("APPLIED",call("POST","/api/customer/credit/extensions/"+eid+"/apply",token("C"),Map.of("conditionsVersion",cv,"challengeId",challenge)).get("status"));
  assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM credit.fink_debit_mandate WHERE contract_id=? AND state='ACTIVE'",Integer.class,contract("C")));
  mandate("C",true); // extension conditions require a new bank-authenticated debit mandate
  money("NORMAL","GENERAL_REPAY",230000,"final-principal");complete();principal("NORMAL",0);
  assertEquals("ACTIVE",jdbc.queryForObject("SELECT status FROM credit.loan_contract WHERE contract_id=?",String.class,contract("NORMAL")));
  assertEquals("REQUESTED",call("POST","/api/customer/credit/contracts/"+contract("NORMAL")+"/closure",token("NORMAL"),null).get("status"));
  activate("REVIEW");invoice("REVIEW",30000,0);mandate("REVIEW",false);UUID review=auto("REVIEW","exhausted-booking");
  owner.execute("CREATE FUNCTION credit.fail_live_review_test() RETURNS trigger LANGUAGE plpgsql AS $$BEGIN IF OLD.contract_id='"+contract("REVIEW")+"'::uuid THEN RAISE EXCEPTION 'CREDIT_TEST_LOCAL_FAILURE';END IF;RETURN NEW;END $$;CREATE TRIGGER zzzz_fail_live_review_test BEFORE UPDATE ON credit.loan_contract FOR EACH ROW EXECUTE FUNCTION credit.fail_live_review_test()");
  complete();state(review,"REVIEW_REQUIRED");assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM credit.fink_booking WHERE intent_id=?",Integer.class,review));
  owner.execute("DROP TRIGGER zzzz_fail_live_review_test ON credit.loan_contract;DROP FUNCTION credit.fail_live_review_test()");
  assertEquals(403,send("POST","/api/staff/credit/funding/"+review+"/recover",tokens.get("staff"),Map.of("reason","fixture bank confirmation")).statusCode());
  call("POST","/api/staff/credit/funding/"+review+"/recover",tokens.get("leader"),Map.of("reason","fixture bank confirmation"));
  call("POST","/api/staff/credit/funding/"+review+"/recover",tokens.get("leader"),Map.of("reason","fixture bank confirmation"));state(review,"RECONCILED");unpaid("REVIEW",0);
 }
}
