package credit.drawdown;

import credit.contract.domain.EligibilityObservation;
import credit.contract.domain.EligibilityObservation.*;
import credit.contract.repository.ContractRepository;
import credit.drawdown.domain.*;
import credit.drawdown.repository.DrawdownRepository;
import credit.drawdown.service.*;
import java.io.PrintWriter;
import java.lang.reflect.*;
import java.math.BigDecimal;
import java.sql.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.logging.Logger;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import static org.assertj.core.api.Assertions.*;

/** Real app-login tests. Fixture owner credentials are test-only child environment variables. */
@EnabledIfEnvironmentVariable(named="CREDIT_PG_TESTS",matches="true")
class DrawdownPostgresTest {
    static DataSource app;
    static JdbcTemplate admin;
    static TransactionTemplate fixtureTransactions;
    record Fixture(UUID member,UUID contract,UUID account,UUID principal,UUID deposit) { }

    @BeforeAll static void dedicatedTargetOnly() {
        String url=System.getenv("CREDIT_DB_URL");
        if(!"jdbc:postgresql://127.0.0.1:15432/fink_credit_dev".equals(url)) throw new IllegalStateException("TEST_TARGET_REJECTED");
        app=new DriverManagerDataSource(url,"fink_credit_app",System.getenv("CREDIT_DB_PASSWORD"));
        var owner=new DriverManagerDataSource(url,"credit_owner",System.getenv("CREDIT_TEST_OWNER_PASSWORD"));
        admin=new JdbcTemplate(owner);
        assertThat(admin.queryForObject("SELECT project_code FROM credit_guard.environment_marker WHERE singleton",String.class)).isEqualTo("credit-extension-dev-v1");
        assertThat(admin.queryForObject("SELECT host(inet_server_addr())",String.class)).isEqualTo("127.0.0.1");
        assertThat(admin.queryForObject("SELECT inet_server_port()",Integer.class)).isEqualTo(15432);
        fixtureTransactions=new TransactionTemplate(new DataSourceTransactionManager(owner));
    }

    static Fixture seed() {
        return fixtureTransactions.execute(tx->{
            var f=new Fixture(UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID());
            admin.update("INSERT INTO credit.test_member(member_id,display_name) VALUES(?,'PHASE03_02_JAVA_TEST')",f.member());
            admin.update("INSERT INTO credit.customer_account(account_id,member_id,account_no,account_kind) VALUES(?,?,?,'CASH')",f.account(),f.member(),"CRTEST-"+f.account().toString().replace("-",""));
            admin.update("INSERT INTO credit.ledger_account(ledger_account_id,code,account_class,normal_side) VALUES(?,?,'ASSET','DEBIT')",f.principal(),"DRAW-"+f.principal());
            admin.update("INSERT INTO credit.ledger_account(ledger_account_id,code,customer_account_id,account_class,normal_side) VALUES(?,?,?,'LIABILITY','CREDIT')",f.deposit(),"DRAW-"+f.deposit(),f.account());
            admin.update("INSERT INTO credit.loan_contract(contract_id,member_id,principal_ledger_account_id,agreed_limit,status,start_date,maturity_date,annual_rate,payment_day,created_at,updated_at) "
                    +"VALUES(?,?,?,1000000,'ACTIVE',(clock_timestamp() AT TIME ZONE 'Asia/Seoul')::date,((clock_timestamp() AT TIME ZONE 'Asia/Seoul')::date+interval '1 year')::date,0.05,15,clock_timestamp(),clock_timestamp())",f.contract(),f.member(),f.principal());
            admin.update("INSERT INTO credit.contract_payout VALUES(?,?,?)",f.contract(),f.account(),f.deposit());
            admin.update("INSERT INTO credit.drawdown_eligibility VALUES(?,'CLEAR','CLEAR','CLEAR','CLEAR',true,clock_timestamp(),'TEST_FIXTURE')",f.member());
            return f;
        });
    }

    static EligibilityProvider fixtureProvider(JdbcTemplate jdbc) {
        return (member,contract)->jdbc.query("SELECT * FROM credit.drawdown_eligibility WHERE member_id=? AND source_kind='TEST_FIXTURE'",
            (r,index)->new EligibilityObservation(member,State.valueOf(r.getString("fds")),State.valueOf(r.getString("delinquency")),
                    r.getBoolean("confirmed")?Verification.CURRENT_FOR_THIS_EVALUATION:Verification.UNKNOWN,
                    r.getTimestamp("observed_at").toInstant(),State.valueOf(r.getString("frozen")),State.valueOf(r.getString("explanation"))),member)
                .stream().findFirst().orElse(null);
    }
    static DrawdownService service(DataSource source,UUID member,Clock clock,boolean providerConfigured) {
        var jdbc=new JdbcTemplate(source);
        var manager=new DataSourceTransactionManager(source);manager.setValidateExistingTransaction(true);
        return new DrawdownService(new ContractRepository(jdbc),new DrawdownRepository(jdbc),()->member,
                providerConfigured?fixtureProvider(jdbc):(m,c)->null,new TransactionTemplate(manager),clock);
    }
    static DrawdownService service(Fixture f) { return service(app,f.member(),Clock.systemUTC(),true); }
    static DrawdownRequest request(Fixture f,long amount,String key) { return new DrawdownRequest(f.contract(),BigDecimal.valueOf(amount),key); }
    static void totals(Fixture f,long principal,long operations) {
        assertThat(admin.queryForObject("SELECT used_principal FROM credit.loan_contract WHERE contract_id=?",BigDecimal.class,f.contract())).isEqualByComparingTo(BigDecimal.valueOf(principal));
        assertThat(admin.queryForObject("SELECT coalesce(sum(l.credit-l.debit),0) FROM credit.journal_line l JOIN credit.journal j USING(journal_id) WHERE ledger_account_id=? AND j.status='POSTED'",BigDecimal.class,f.deposit())).isEqualByComparingTo(BigDecimal.valueOf(principal));
        assertThat(admin.queryForObject("SELECT count(*) FROM credit.drawdown_operation WHERE contract_id=?",Long.class,f.contract())).isEqualTo(operations);
    }
    static void error(Runnable work,DrawdownError expected) {
        assertThatThrownBy(work::run).isInstanceOfSatisfying(DrawdownViolation.class,e->assertThat(e.error()).isEqualTo(expected));
    }

    @Test void oneWonAdditionalFullLimitAndOriginalResultReplay() {
        var f=seed();var service=service(f);
        var first=service.drawdown(request(f,1,"one"));
        assertThat(service.drawdown(request(f,123456,"additional")).principalAfter()).isEqualByComparingTo("123457");
        assertThat(service.drawdown(request(f,876543,"remaining")).availableAfter()).isEqualByComparingTo("0");
        admin.update("UPDATE credit.drawdown_eligibility SET fds='RESTRICTED',observed_at=clock_timestamp()-interval '1 day' WHERE member_id=?",f.member());
        admin.update("UPDATE credit.customer_account SET status='FROZEN' WHERE account_id=?",f.account());
        assertThat(service.drawdown(request(f,1,"one"))).isEqualTo(first);
        assertThat(service(app,f.member(),Clock.fixed(Instant.now().plusSeconds(400L*86400),ZoneOffset.UTC),true)
                .drawdown(request(f,1,"one"))).isEqualTo(first);
        error(()->service.drawdown(request(f,2,"one")),DrawdownError.IDEMPOTENCY_CONFLICT);
        totals(f,1000000,3);
    }
    @Test void unconfiguredProvidersAndWrongOwnerAreClosed() {
        var f=seed();
        error(()->service(app,null,Clock.systemUTC(),true).drawdown(request(f,1,"no-actor")),DrawdownError.UNVERIFIED_EXECUTION_CONTEXT);
        error(()->service(app,f.member(),Clock.systemUTC(),false).drawdown(request(f,1,"no-provider")),DrawdownError.ELIGIBILITY_UNKNOWN);
        var other=seed();
        error(()->service(app,other.member(),Clock.systemUTC(),true).drawdown(request(f,1,"foreign")),DrawdownError.CONTRACT_OWNER_MISMATCH);
        totals(f,0,0);
    }
    @Test void failureAfterFinancialDmlRollsBackAndSameKeyCanRetry() {
        var f=seed();var source=new ProbeSource(app,Fault.AFTER_EXECUTE);
        error(()->service(source,f.member(),Clock.systemUTC(),true).drawdown(request(f,50,"rollback-retry")),DrawdownError.TRANSACTION_TEMPORARILY_FAILED);
        totals(f,0,0);
        assertThat(service(f).drawdown(request(f,50,"rollback-retry")).principalAfter()).isEqualByComparingTo("50");
        totals(f,50,1);
    }
    @Test void committedButResponseLostReturnsUnknownAndRestoresOnlyOneSuccess() {
        var f=seed();var source=new ProbeSource(app,Fault.AFTER_COMMIT);
        error(()->service(source,f.member(),Clock.systemUTC(),true).drawdown(request(f,75,"lost-response")),DrawdownError.TRANSACTION_OUTCOME_UNKNOWN);
        totals(f,75,1);
        admin.update("UPDATE credit.drawdown_eligibility SET explanation='RESTRICTED' WHERE member_id=?",f.member());
        var recovered=service(f).drawdown(request(f,75,"lost-response"));
        assertThat(recovered.principalAfter()).isEqualByComparingTo("75");
        totals(f,75,1);
    }
    @Test void jdbcReadsAndBothFunctionsShareOneTransactionConnection() {
        var f=seed();var source=new ProbeSource(app,Fault.NONE);
        service(source,f.member(),Clock.systemUTC(),true).drawdown(request(f,123,"one-connection"));
        assertThat(source.connections.get()).isEqualTo(1);
        totals(f,123,1);
    }
    @Test void simultaneousOverLimitRequestsHaveExactlyOneSuccess() throws Exception {
        var f=seed();var pool=Executors.newFixedThreadPool(2);var start=new CountDownLatch(1);
        try {
            List<Future<String>> results=new ArrayList<>();
            for(String key:List.of("race-a","race-b")) results.add(pool.submit(()->{
                start.await();try {service(f).drawdown(request(f,600000,key));return "SUCCESS";}
                catch(DrawdownViolation e){return e.code();}
            }));
            start.countDown();List<String> codes=new ArrayList<>();for(var result:results)codes.add(result.get(10,TimeUnit.SECONDS));
            assertThat(codes).containsExactlyInAnyOrder("SUCCESS","INSUFFICIENT_CREDIT_LIMIT");
            totals(f,600000,1);
        } finally {pool.shutdownNow();}
    }
    @Test void clockIsReadAfterContractLockAcquisition() throws Exception {
        var f=seed();var clock=new AdjustableClock();var pool=Executors.newSingleThreadExecutor();
        try(Connection blocker=app.getConnection()) {
            blocker.setAutoCommit(false);
            try(var s=blocker.prepareStatement("SELECT contract_id FROM credit.loan_contract WHERE contract_id=? FOR UPDATE")) {s.setObject(1,f.contract());s.executeQuery().close();}
            var future=pool.submit(()->{try {service(app,f.member(),clock,true).drawdown(request(f,1,"wait-clock"));return "WRONG_SUCCESS";}catch(DrawdownViolation e){return e.code();}});
            long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(4);boolean waiting=false;
            while(System.nanoTime()<deadline) {
                waiting=admin.queryForObject("SELECT count(*) FROM pg_stat_activity WHERE datname='fink_credit_dev' AND usename='fink_credit_app' AND wait_event_type='Lock'",Long.class)>0;
                if(waiting)break;Thread.sleep(20);
            }
            assertThat(waiting).isTrue();clock.now.set(Instant.now().plusSeconds(61));blocker.commit();
            assertThat(future.get(8,TimeUnit.SECONDS)).isEqualTo("ELIGIBILITY_EXPIRED");totals(f,0,0);
        } finally {pool.shutdownNow();}
    }

    static final class AdjustableClock extends Clock {
        final AtomicReference<Instant> now=new AtomicReference<>(Instant.now());
        public ZoneId getZone(){return ZoneOffset.UTC;} public Clock withZone(ZoneId z){return this;}
        public Instant instant(){return now.get();}
    }
    enum Fault { NONE,AFTER_EXECUTE,AFTER_COMMIT }
    /** Fault injection is exclusively test code, never a production flag or endpoint. */
    static final class ProbeSource implements DataSource {
        final DataSource delegate;final Fault fault;final AtomicBoolean fired=new AtomicBoolean();final AtomicInteger connections=new AtomicInteger();
        ProbeSource(DataSource delegate,Fault fault){this.delegate=delegate;this.fault=fault;}
        public Connection getConnection() throws SQLException {
            connections.incrementAndGet();Connection raw=delegate.getConnection();
            return (Connection)Proxy.newProxyInstance(Connection.class.getClassLoader(),new Class<?>[]{Connection.class},(p,m,a)->{
                Object result=invoke(m,raw,a);
                if(m.getName().equals("commit") && fault==Fault.AFTER_COMMIT && fired.compareAndSet(false,true))
                    throw new SQLException("TEST_ONLY_RESPONSE_LOST","08006");
                if(m.getName().equals("prepareStatement") && a!=null && a[0] instanceof String text && (text.contains("credit.execute_drawdown") || text.contains("credit.execute_repayment"))) {
                    PreparedStatement statement=(PreparedStatement)result;
                    return Proxy.newProxyInstance(PreparedStatement.class.getClassLoader(),new Class<?>[]{PreparedStatement.class},(q,method,args)->{
                        Object value=invoke(method,statement,args);
                        if(method.getName().equals("executeQuery") && fault==Fault.AFTER_EXECUTE && fired.compareAndSet(false,true))
                            throw new SQLException("TEST_ONLY_AFTER_DML","40001");
                        return value;
                    });
                }
                return result;
            });
        }
        static Object invoke(Method m,Object target,Object[] args) throws Throwable {
            try{return m.invoke(target,args);}catch(InvocationTargetException e){throw e.getCause();}
        }
        public Connection getConnection(String u,String p)throws SQLException{return getConnection();}
        public PrintWriter getLogWriter()throws SQLException{return delegate.getLogWriter();}
        public void setLogWriter(PrintWriter w)throws SQLException{delegate.setLogWriter(w);}
        public void setLoginTimeout(int s)throws SQLException{delegate.setLoginTimeout(s);}
        public int getLoginTimeout()throws SQLException{return delegate.getLoginTimeout();}
        public Logger getParentLogger(){return Logger.getLogger("credit.test");}
        public <T>T unwrap(Class<T> t)throws SQLException{return delegate.unwrap(t);}
        public boolean isWrapperFor(Class<?> t)throws SQLException{return delegate.isWrapperFor(t);}
    }
}
