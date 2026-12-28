package internal.ledger;

import internal.ledger.dto.LedgerEntryResponse;
import internal.ledger.dto.LedgerTransferRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.*;

// 승인번호 없는 교육용 입금을 실제 PostgreSQL 권한 · 제약 · 트랜잭션과 실제 Redis 비밀번호 잠금으로 확인한다.
@EnabledIfEnvironmentVariable(named = "FINK_LEDGER_TEST_PG_PORT", matches = "[0-9]{4,5}")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE,
        classes = {LedgerTestConfiguration.class, EducationalDepositPostgresTest.TestBeans.class},
        properties = {"spring.jpa.hibernate.ddl-auto=none", "spring.sql.init.mode=never",
                "fink.ledger.deposit.educational.enabled=true",
                "fink.ledger.deposit.educational.self-approval.enabled=true"})
class EducationalDepositPostgresTest {
    @Autowired
    private LedgerService service;
    @Autowired
    private RejectingStore store;
    @Autowired
    private JdbcTemplate appJdbc;
    @Autowired
    private StringRedisTemplate redis;

    private JdbcTemplate admin;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        LedgerPostgresTest.database(registry);
    }

    @BeforeEach
    void prepare() throws Exception {
        DriverManagerDataSource jdbc = new DriverManagerDataSource(
                "jdbc:postgresql://127.0.0.1:" + System.getenv("FINK_LEDGER_TEST_PG_PORT") + "/fink_api0201_test",
                "fink_test_admin", System.getenv("FINK_LEDGER_TEST_ADMIN_PASSWORD"));
        admin = new JdbcTemplate(jdbc);
        // 이번 실행기가 만든 1회용 DB 인지 확인한 뒤에만 표를 다시 만든다.
        assertEquals(Boolean.TRUE, admin.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM fink_fixture_owner WHERE run_id = CAST(? AS uuid))",
                Boolean.class, System.getenv("FINK_LEDGER_FIXTURE_ID")));
        cleanUp();
        ResourceDatabasePopulator schema = new ResourceDatabasePopulator(new ClassPathResource("ledger-test-schema.sql"),
                new ClassPathResource("ledger-request-link-proposal.sql"));
        schema.setSqlScriptEncoding("UTF-8");
        schema.execute(jdbc);
        // 운영에 쓰는 SQL 파일을 그대로 실행한다. 두 번 실행해도 같다.
        for (String file : List.of("db/ledger-transfer-write.sql", "db/educational-deposit-self-approval.sql",
                "db/educational-deposit-self-approval.sql")) {
            admin.execute(new ClassPathResource(file).getContentAsString(StandardCharsets.UTF_8));
        }
        store.reject = false;
        redis.delete(redis.keys("fink:ledger:account-auth:*"));
    }

    // 다른 격리 시험이 회원 표를 다시 만들 수 있게 승인 표와 함수를 지운다.
    @AfterEach
    void cleanUp() {
        admin.execute("DROP FUNCTION IF EXISTS public.issue_educational_deposit_approval(bigint, bigint, numeric)");
        admin.execute("DROP TABLE IF EXISTS public.educational_deposit_approval");
    }

    @Test
    void depositIsRecordedWithItsOwnApprovalAndReplayAddsNothing() {
        BigDecimal before = balance();
        LedgerEntryResponse first = service.create(7L, deposit("RQ-EDU-1", "300"));
        assertEquals(before.add(new BigDecimal("300")), balance());
        assertEquals(1, approvals());
        // 승인 기록 : 원장 요청과 이어지고 , 운영자가 아니라 원장 앱이 만든 것으로 남는다
        assertEquals("fink_ledger_app", admin.queryForObject("""
                SELECT a.issued_by::text FROM educational_deposit_approval a
                JOIN ledger_request_link l ON a.reference_hash = public.digest(l.deposit_reference, 'sha256')
                WHERE l.request_no = 'RQ-EDU-1' AND a.member_id = l.member_id AND a.account_id = l.account_id AND a.amount = 300
                """, String.class));

        assertEquals(first.getTxNo(), service.create(7L, deposit("RQ-EDU-1", "300")).getTxNo());
        assertEquals(first.getTxNo(), service.readRequest(7L, 1L, "RQ-EDU-1").getTxNo());
        assertEquals(before.add(new BigDecimal("300")), balance());
        assertEquals(1, approvals());
        // 같은 요청번호로 금액을 바꾸면 거절한다
        assertCode(LedgerErrorCode.REQUEST_CONFLICT, deposit("RQ-EDU-1", "301"));
        assertEquals(1, approvals());
    }

    @Test
    void applicationCannotWriteApprovalsDirectlyAndFunctionChecksItsInput() {
        assertFalse(appJdbc.queryForObject("SELECT has_table_privilege('educational_deposit_approval', 'INSERT, UPDATE, DELETE')", Boolean.class));
        assertThrows(DataAccessException.class, () -> appJdbc.update(
                "INSERT INTO educational_deposit_approval(reference_hash, member_id, account_id, amount, expires_at) "
                        + "VALUES (public.digest('x', 'sha256'), 7, 1, 300, clock_timestamp() + interval '1 hour')"));
        String issue = "SELECT public.issue_educational_deposit_approval(?, ?, CAST(? AS numeric))";
        for (String amount : List.of("0", "-1", "1.5", "1000000000000000000")) {
            assertThrows(DataAccessException.class, () -> appJdbc.queryForObject(issue, String.class, 7L, 1L, amount));
        }
        assertThrows(DataAccessException.class, () -> appJdbc.queryForObject(issue, String.class, 8L, 1L, "300"));
        assertEquals(0, approvals());
        assertEquals(0, admin.queryForObject("""
                SELECT count(*) FROM pg_proc p CROSS JOIN LATERAL aclexplode(p.proacl) x
                WHERE p.proname = 'issue_educational_deposit_approval' AND x.grantee = 0
                """, Integer.class));
    }

    @Test
    void wrongPasswordAndLockLeaveBalanceAndApprovalsUntouched() {
        BigDecimal before = balance();
        LedgerTransferRequest wrong = deposit("RQ-EDU-PW", "300");
        wrong.setAccountPassword("9999");
        for (int i = 0; i < 4; i++) assertCode(LedgerErrorCode.ACCOUNT_PASSWORD_MISMATCH, wrong);
        assertCode(LedgerErrorCode.ACCOUNT_PASSWORD_LOCKED, wrong);
        // 잠긴 뒤에는 맞는 비밀번호도 거절한다
        assertCode(LedgerErrorCode.ACCOUNT_PASSWORD_LOCKED, deposit("RQ-EDU-PW", "300"));
        assertEquals(before, balance());
        assertEquals(0, approvals());
    }

    @Test
    void rejectsUnownedAccountsAndInvalidAmounts() {
        BigDecimal before = balance();
        assertEquals(LedgerErrorCode.NOT_FOUND, assertThrows(LedgerException.class,
                () -> service.create(8L, deposit("RQ-EDU-OTHER", "300"))).getErrorCode());
        for (String amount : List.of("0", "-1", "1.01", "1000000000000000000")) {
            assertCode(LedgerErrorCode.INVALID_INPUT, deposit("RQ-EDU-AMOUNT", amount));
        }
        // 고객이 만들어 넣은 승인번호는 모양이 같아도 승인으로 인정하지 않는다
        for (String made : List.of("srv-0123456789abcdef0123456789abcdef", "0123456789abcdef0123456789abcdef", "approved")) {
            LedgerTransferRequest forged = deposit("RQ-EDU-FORGED", "300");
            forged.setDepositReference(made);
            assertCode(LedgerErrorCode.DEPOSIT_NOT_APPROVED, forged);
        }
        assertEquals(before, balance());
        assertEquals(0, approvals());
    }

    @Test
    void approvalDisappearsWhenTheLedgerTransactionFails() {
        BigDecimal before = balance();
        store.reject = true;
        assertThrows(IllegalStateException.class, () -> service.create(7L, deposit("RQ-EDU-FAIL", "300")));
        assertEquals(before, balance());
        assertEquals(0, approvals());
        store.reject = false;
        service.create(7L, deposit("RQ-EDU-FAIL", "300"));
        assertEquals(before.add(new BigDecimal("300")), balance());
        assertEquals(1, approvals());
    }

    // 예전 앱 : 운영자가 발급한 승인번호 입금은 그대로 되고 , 한 번만 쓸 수 있다
    @Test
    void operatorIssuedReferenceStillWorksOnce() {
        String reference = "0123456789abcdef0123456789abcdef";
        admin.update("INSERT INTO educational_deposit_approval(reference_hash, member_id, account_id, amount, expires_at) "
                + "VALUES (public.digest(?, 'sha256'), 7, 1, 300, clock_timestamp() + interval '15 minutes')", reference);
        LedgerTransferRequest old = deposit("RQ-EDU-OLD", "300");
        old.setDepositReference(reference);
        String tx = service.create(7L, old).getTxNo();
        assertEquals(tx, service.create(7L, old).getTxNo());
        LedgerTransferRequest again = deposit("RQ-EDU-OLD-2", "300");
        again.setDepositReference(reference);
        assertCode(LedgerErrorCode.REQUEST_CONFLICT, again);
        // 운영자 승인으로 끝난 요청번호를 승인번호 없이 다시 보내면 같은 요청으로 보지 않는다
        assertCode(LedgerErrorCode.REQUEST_CONFLICT, deposit("RQ-EDU-OLD", "300"));
        assertEquals(1, approvals());
    }

    @Test
    void simultaneousSameRequestPostsOnlyOnce() throws Exception {
        BigDecimal before = balance();
        List<LedgerTransferRequest> same = new ArrayList<>();
        for (int i = 0; i < 8; i++) same.add(deposit("RQ-EDU-SAME", "300"));
        assertEquals(1, together(same).stream().distinct().count());
        assertEquals(before.add(new BigDecimal("300")), balance());
        assertEquals(1, approvals());
    }

    @Test
    void simultaneousDifferentDepositsAddUp() throws Exception {
        BigDecimal before = balance();
        List<LedgerTransferRequest> requests = new ArrayList<>();
        int sum = 0;
        for (int i = 1; i <= 8; i++) {
            requests.add(deposit("RQ-EDU-MANY-" + i, String.valueOf(i * 100)));
            sum += i * 100;
        }
        assertEquals(8, together(requests).stream().distinct().count());
        assertEquals(before.add(new BigDecimal(sum)), balance());
        assertEquals(8, approvals());
        assertEquals(8, admin.queryForObject("SELECT count(DISTINCT deposit_reference) FROM ledger_request_link WHERE deposit_reference LIKE 'srv-%'", Integer.class));
    }

    // 한꺼번에 보내고 , 동시에 써서 취소된 것은 큐 처리기처럼 같은 요청번호로 다시 보낸다.
    private List<String> together(List<LedgerTransferRequest> requests) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(requests.size());
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<String>> results = new ArrayList<>();
            for (LedgerTransferRequest request : requests) {
                results.add(pool.submit(() -> {
                    start.await();
                    for (int attempt = 0; ; attempt++) {
                        try {
                            return service.create(7L, request).getTxNo();
                        } catch (DataAccessException conflict) {
                            if (attempt == 40) throw conflict;
                            Thread.sleep(10L + (long) (Math.random() * 40));
                        }
                    }
                }));
            }
            start.countDown();
            List<String> numbers = new ArrayList<>();
            for (Future<String> result : results) numbers.add(result.get());
            return numbers;
        } finally {
            pool.shutdownNow();
        }
    }

    private BigDecimal balance() {
        return service.readBalance(7L, 1L).getBalanceAfter();
    }

    private int approvals() {
        return admin.queryForObject("SELECT count(*) FROM educational_deposit_approval", Integer.class);
    }

    private void assertCode(LedgerErrorCode expected, LedgerTransferRequest request) {
        assertEquals(expected, assertThrows(LedgerException.class, () -> service.create(7L, request)).getErrorCode());
    }

    private LedgerTransferRequest deposit(String requestNo, String amount) {
        LedgerTransferRequest request = new LedgerTransferRequest();
        request.setRequestNo(requestNo);
        request.setAccountId(1L);
        request.setRequestType("입금");
        request.setAmount(new BigDecimal(amount));
        request.setAccountPassword("1234");
        return request;
    }

    @TestConfiguration(proxyBeanMethods = false)
    @Import(JdbcEducationalDepositVerifier.class)
    static class TestBeans {
        @Bean
        RejectingStore rejectingStore(JdbcTemplate jdbc) {
            return new RejectingStore(jdbc);
        }
    }

    static class RejectingStore extends JdbcLedgerRequestStore {
        private volatile boolean reject;

        RejectingStore(JdbcTemplate jdbc) {
            super(jdbc);
        }

        @Override
        public void insert(Link link) {
            if (reject) throw new IllegalStateException("link rejected");
            super.insert(link);
        }
    }
}
