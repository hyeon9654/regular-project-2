package internal.ledger;

import internal.ledger.dto.LedgerEntryResponse;
import internal.ledger.dto.LedgerTransferRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

// 격리 DB 실행기가 지정한 PostgreSQL에서 실제 제약, 권한, 동시성 및 롤백을 검증한다.
@EnabledIfEnvironmentVariable(named = "FINK_LEDGER_TEST_PG_PORT", matches = "[0-9]{4,5}")
// ===== 기존 코드 =====
// 운영 InternalApplication을 시작점으로 사용해 서버2의 설정을 모두 읽었다.
// @SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE,
//         classes = {com.bank.internal.InternalApplication.class, LedgerPostgresTest.TestBeans.class},
//         properties = {"spring.jpa.hibernate.ddl-auto=none", "spring.sql.init.mode=never"})
// ===== 변경 이유 =====
// 비웹 테스트에서는 HttpSecurity가 없다. 운영 mTLS 설정까지 로딩하면 원장 검증 전에 실패한다.
// ===== 변경된 코드 =====
// 원장 테스트 구성과 기존 승인·요청 저장소 픽스처로 실제 PostgreSQL 트랜잭션을 검증한다.
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE,
        classes = {LedgerTestConfiguration.class, LedgerPostgresTest.TestBeans.class},
        properties = {"spring.jpa.hibernate.ddl-auto=none", "spring.sql.init.mode=never"})
class LedgerPostgresTest {
    private static final String SENDER_ACCOUNT_NO = "110-1000";
    private static final String RECIPIENT_ACCOUNT_NO = "110-2000";

    @Autowired
    private LedgerService service;
    @Autowired
    private LedgerRestrictionService restrictions;
    @Autowired
    private TestRequestStore store;
    @Autowired
    private JdbcTemplate appJdbc;

    private JdbcTemplate admin;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("fink.ledger.account-auth.enabled", () -> true);
        registry.add("spring.data.redis.host", () -> "127.0.0.1");
        registry.add("spring.data.redis.port", () -> System.getenv("FINK_AUTH_TEST_REDIS_PORT"));
        registry.add("spring.data.redis.password", () -> System.getenv("FINK_AUTH_TEST_REDIS_PASSWORD"));
        registry.add("spring.datasource.url", LedgerPostgresTest::url);
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
        registry.add("spring.datasource.username", () -> "fink_ledger_app");
        registry.add("spring.datasource.password", () -> System.getenv("FINK_LEDGER_TEST_APP_PASSWORD"));
    }

    @BeforeEach
    void prepare() {
        DriverManagerDataSource jdbc = new DriverManagerDataSource(url(), "fink_test_admin",
                System.getenv("FINK_LEDGER_TEST_ADMIN_PASSWORD"));
        // 테스트 이름·포트가 같더라도 이번 실행기가 만든 DB인지 확인한 뒤에만 픽스처를 재생성한다.
        admin = new JdbcTemplate(jdbc);
        String runId = System.getenv("FINK_LEDGER_FIXTURE_ID");
        if (runId == null || !Boolean.TRUE.equals(admin.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM fink_fixture_owner WHERE run_id = CAST(? AS uuid))",
                Boolean.class, runId))) {
            throw new IllegalStateException("Run the isolated ledger-local test launcher.");
        }
        ResourceDatabasePopulator schema = new ResourceDatabasePopulator(new ClassPathResource("ledger-test-schema.sql"),
                new ClassPathResource("ledger-request-link-proposal.sql"));
        schema.setSqlScriptEncoding("UTF-8");
        schema.execute(jdbc);
        store.race = null;
        store.rejectInsert = false;
    }

    @Test
    void depositAndWithdrawalAppendWithInsertOnlyRightsAndSupportLookup() {
        assertFalse(appJdbc.queryForObject("SELECT has_table_privilege('ledger', 'UPDATE')", Boolean.class));
        assertFalse(appJdbc.queryForObject("SELECT has_table_privilege('ledger', 'DELETE')", Boolean.class));
        LedgerTransferRequest deposit = request("RQ-DEPOSIT", "입금", "300");
        LedgerEntryResponse added = service.create(7L, deposit);
        assertEquals(added.getTxNo(), service.create(7L, deposit).getTxNo());
        assertEquals(LedgerErrorCode.REQUEST_CONFLICT, assertThrows(LedgerException.class,
                () -> service.create(7L, request("RQ-OTHER", "입금", "300"))).getErrorCode());
        LedgerEntryResponse withdrawn = service.create(7L, request("RQ-WITHDRAWAL", "출금", "500"));
        assertEquals(new BigDecimal("-500"), withdrawn.getAmount());
        assertEquals(new BigDecimal("800"), service.readBalance(7L, 1L).getBalanceAfter());
        assertEquals(withdrawn.getTxNo(), service.readRequest(7L, 1L, "RQ-WITHDRAWAL").getTxNo());
        assertEquals(added.getTxNo(), service.readHistory(7L, 1L, withdrawn.getEntryId(), 1).get(0).getTxNo());
        assertEquals(3, admin.queryForObject("SELECT COUNT(*) FROM ledger", Integer.class));
    }

    @Test
    void withdrawRequiresMatchingReleaseOfTheFreeze() {
        Long freezeId = restriction(1, "동결", null);
        restriction(2, "해제", freezeId); // 다른 계좌의 해제는 무효다.
        LedgerTransferRequest withdrawal = request("RQ-WITHDRAWAL", "출금", "500");
        assertEquals(LedgerErrorCode.WITHDRAWAL_RESTRICTED,
                assertThrows(LedgerException.class, () -> service.create(7L, withdrawal)).getErrorCode());
        assertEquals(1, admin.queryForObject("SELECT COUNT(*) FROM ledger", Integer.class));
    }

    @Test
    void restrictionCommandsReplayAndReleaseOnlyTheTargetCase() throws SQLException {
        var first = new LedgerRestrictionService.Command(LedgerRestrictionService.Action.FREEZE,
                1L, "FD-1", "RQ-1", null, null, null);
        var other = new LedgerRestrictionService.Command(LedgerRestrictionService.Action.FREEZE,
                1L, "FD-2", "RQ-2", null, null, null);
        try (var connection = admin.getDataSource().getConnection(); var statement = connection.createStatement()) {
            connection.setAutoCommit(false);
            statement.execute("SELECT pg_advisory_xact_lock_shared(-1)");
            assertEquals(LedgerErrorCode.RESTRICTION_BUSY, assertThrows(LedgerException.class,
                    () -> restrictions.apply(7, "EX-1", first)).getErrorCode());
            connection.rollback();
        }
        var applied = restrictions.apply(7, "EX-1", first);
        assertTrue(applied.accountFrozen());
        assertEquals("00000001", applied.restriction().registeredBy());
        assertEquals("00000002", applied.restriction().approvedBy());
        assertEquals(applied, restrictions.apply(7, "EX-1", first));
        assertEquals(applied, restrictions.read(7, "EX-1"));
        assertEquals(LedgerErrorCode.NOT_FOUND, assertThrows(LedgerException.class,
                () -> restrictions.read(8, "EX-1")).getErrorCode());
        assertEquals(LedgerErrorCode.REQUEST_CONFLICT, assertThrows(LedgerException.class,
                () -> restrictions.apply(7, "EX-1", other)).getErrorCode());
        var otherApplied = restrictions.apply(7, "EX-2", other);

        var mismatched = new LedgerRestrictionService.Command(LedgerRestrictionService.Action.RELEASE,
                1L, "FD-1", "RQ-1", otherApplied.restriction().restrictionId(), "EMP-1", "EMP-2");
        assertEquals(LedgerErrorCode.REQUEST_CONFLICT, assertThrows(LedgerException.class,
                () -> restrictions.apply(7, "RL-1", mismatched)).getErrorCode());
        var release = new LedgerRestrictionService.Command(LedgerRestrictionService.Action.RELEASE,
                1L, "FD-1", "RQ-1", applied.restriction().restrictionId(), "EMP-1", "EMP-2");
        var released = restrictions.apply(7, "RL-1", release);
        assertEquals(released, restrictions.apply(7, "RL-1", release));
        assertEquals("해제", released.restriction().action());
        assertTrue(released.accountFrozen());
        assertEquals(otherApplied, restrictions.active(7, 1, "FD-2"));
        assertThrows(LedgerException.class, () -> restrictions.active(7, 1, "FD-1"));
        assertEquals(3, admin.queryForObject("SELECT count(*) FROM public.restriction", Integer.class));
    }

    @Test
    void ledgerInsertRollsBackWhenRequestLinkFails() {
        store.rejectInsert = true;
        assertThrows(IllegalStateException.class, () -> service.create(7L, request("RQ-FAIL", "출금", "500")));
        assertEquals(1, admin.queryForObject("SELECT COUNT(*) FROM ledger", Integer.class));
        assertEquals(0, admin.queryForObject("SELECT COUNT(*) FROM ledger_request_link", Integer.class));
    }

    @Test
    void twoConcurrentWithdrawalsCannotSpendTheSameBalance() throws Exception {
        LedgerTransferRequest first = request("RQ-1", "출금", "700");
        LedgerTransferRequest second = request("RQ-2", "출금", "700");
        List<String> states = runTogether(first, second);
        assertTrue(states.contains("committed"));
        assertTrue(states.contains("40001"), states.toString());
        assertEquals(new BigDecimal("300"), service.readBalance(7L, 1L).getBalanceAfter());
        LedgerTransferRequest failed = "committed".equals(states.get(0)) ? second : first;
        assertEquals(LedgerErrorCode.INSUFFICIENT_FUNDS,
                assertThrows(LedgerException.class, () -> service.create(7L, failed)).getErrorCode());
    }

    @Test
    void concurrentSameRequestCanOnlyPostOneLedgerEntry() throws Exception {
        LedgerTransferRequest request = request("RQ-1", "출금", "500");
        List<String> states = runTogether(request, request);
        assertTrue(states.contains("committed"));
        assertTrue(states.contains("40001") || states.contains("23505"), states.toString());
        assertEquals(2, admin.queryForObject("SELECT COUNT(*) FROM ledger", Integer.class));
        assertEquals(1, admin.queryForObject("SELECT COUNT(*) FROM ledger_request_link", Integer.class));
        assertEquals(service.readBalance(7L, 1L).getTxNo(), service.create(7L, request).getTxNo());
    }

    @Test
    void transferToAnotherMembersAccountPostsBothSidesAndCanBeReadBySender() {
        fundRecipient("500");
        LedgerTransferRequest request = transfer("RQ-TRANSFER", 1L, RECIPIENT_ACCOUNT_NO, "300");

        LedgerEntryResponse outgoing = service.create(7L, request);
        LedgerEntryResponse incoming = service.readBalance(8L, 2L);
        assertEquals("이체출금", outgoing.getEntryType());
        assertEquals(new BigDecimal("-300"), outgoing.getAmount());
        assertEquals(new BigDecimal("700"), outgoing.getBalanceAfter());
        assertEquals("이체입금", incoming.getEntryType());
        assertEquals(new BigDecimal("300"), incoming.getAmount());
        assertEquals(new BigDecimal("800"), incoming.getBalanceAfter());
        assertEquals(outgoing.getRecipientTxNo(), incoming.getTxNo());
        assertNotEquals(outgoing.getTxNo(), incoming.getTxNo());
        assertEquals(2, admin.queryForObject("""
                SELECT count(*) FROM ledger WHERE amount = 300 AND (
                    (tx_no = ? AND counterparty_account_no = ?) OR
                    (tx_no = ? AND counterparty_account_no = ?))
                """, Integer.class, outgoing.getTxNo(), RECIPIENT_ACCOUNT_NO, incoming.getTxNo(), SENDER_ACCOUNT_NO));
        assertEquals(incoming.getTxNo(), service.readRequest(7L, 1L, "RQ-TRANSFER").getRecipientTxNo());
        assertLedgerError(LedgerErrorCode.NOT_FOUND, () -> service.readRequest(8L, 2L, "RQ-TRANSFER"));
    }

    @Test
    void rejectsSameAccountUnownedSenderAndMissingAccounts() {
        fundRecipient("500");
        assertLedgerError(LedgerErrorCode.INVALID_INPUT,
                () -> service.create(7L, transfer("RQ-SAME", 1L, SENDER_ACCOUNT_NO, "100")));
        assertLedgerError(LedgerErrorCode.NOT_FOUND,
                () -> service.create(7L, transfer("RQ-NOT-MINE", 2L, SENDER_ACCOUNT_NO, "100")));
        assertLedgerError(LedgerErrorCode.NOT_FOUND,
                () -> service.create(7L, transfer("RQ-MISSING-SENDER", 90L, RECIPIENT_ACCOUNT_NO, "100")));
        assertLedgerError(LedgerErrorCode.NOT_FOUND,
                () -> service.create(7L, transfer("RQ-MISSING-RECIPIENT", 1L, "110-9999", "100")));
        assertEquals(2, admin.queryForObject("SELECT COUNT(*) FROM ledger", Integer.class));
    }

    @Test
    void rejectsInsufficientFundsAndRecipientOverflow() {
        fundRecipient("999999999999999999");
        assertLedgerError(LedgerErrorCode.INSUFFICIENT_FUNDS,
                () -> service.create(7L, transfer("RQ-INSUFFICIENT", 1L, RECIPIENT_ACCOUNT_NO, "1001")));
        assertLedgerError(LedgerErrorCode.INVALID_BALANCE,
                () -> service.create(7L, transfer("RQ-OVERFLOW", 1L, RECIPIENT_ACCOUNT_NO, "1")));
        assertEquals(2, admin.queryForObject("SELECT COUNT(*) FROM ledger", Integer.class));
    }

    @Test
    void bothDebitFreezesPreventTransferAndLinkedReleasesAllowIt() {
        fundRecipient("500");
        LedgerTransferRequest request = transfer("RQ-FROZEN", 1L, RECIPIENT_ACCOUNT_NO, "100");
        Long first = restriction(1, "동결", null);
        Long second = restriction(1, "동결", null);
        restriction(1, "해제", first);
        assertLedgerError(LedgerErrorCode.TRANSFER_RESTRICTED, () -> service.create(7L, request));
        restriction(1, "해제", second);
        restriction(2, "동결", null);
        assertEquals(new BigDecimal("900"), service.create(7L, request).getBalanceAfter());
    }

    @Test
    void secondLedgerInsertFailureRollsBackSenderAndLink() {
        fundRecipient("500");
        admin.execute("ALTER TABLE ledger ADD CHECK (entry_type <> '이체입금')");
        LedgerTransferRequest request = transfer("RQ-FAIL-CREDIT", 1L, RECIPIENT_ACCOUNT_NO, "300");

        assertEquals("23514", attempt(7L, request));
        assertEquals(2, admin.queryForObject("SELECT COUNT(*) FROM ledger", Integer.class));
        assertEquals(0, admin.queryForObject("SELECT COUNT(*) FROM ledger_request_link", Integer.class));
        assertEquals(new BigDecimal("1000"), service.readBalance(7L, 1L).getBalanceAfter());
        assertEquals(new BigDecimal("500"), service.readBalance(8L, 2L).getBalanceAfter());
    }

    @Test
    void transferReplayReturnsBothNumbersAndRejectsDifferentAccountOrAmount() {
        fundRecipient("500");
        LedgerTransferRequest request = transfer("RQ-REPLAY", 1L, RECIPIENT_ACCOUNT_NO, "300");
        LedgerEntryResponse first = service.create(7L, request);
        LedgerEntryResponse repeated = service.create(7L, transfer("RQ-REPLAY", 1L, RECIPIENT_ACCOUNT_NO, "300.00"));
        assertEquals(first.getTxNo(), repeated.getTxNo());
        assertEquals(first.getRecipientTxNo(), repeated.getRecipientTxNo());
        assertLedgerError(LedgerErrorCode.REQUEST_CONFLICT,
                () -> service.create(7L, transfer("RQ-REPLAY", 1L, "110-3000", "300")));
        assertLedgerError(LedgerErrorCode.REQUEST_CONFLICT,
                () -> service.create(7L, transfer("RQ-REPLAY", 1L, RECIPIENT_ACCOUNT_NO, "301")));
        assertLedgerError(LedgerErrorCode.REQUEST_CONFLICT,
                () -> service.create(7L, request("RQ-REPLAY", "출금", "300")));
        assertEquals(4, admin.queryForObject("SELECT COUNT(*) FROM ledger", Integer.class));
    }

    @Test
    void simultaneousDuplicateTransfersPostOnlyOnePair() throws Exception {
        fundRecipient("500");
        LedgerTransferRequest request = transfer("RQ-PAIR", 1L, RECIPIENT_ACCOUNT_NO, "700");
        List<String> states = runTogether(request, request);
        assertTrue(states.contains("committed"));
        assertTrue(states.contains("40001") || states.contains("23505"), states.toString());
        assertEquals(4, admin.queryForObject("SELECT COUNT(*) FROM ledger", Integer.class));
        assertEquals(1, admin.queryForObject("SELECT COUNT(*) FROM ledger_request_link", Integer.class));
        LedgerEntryResponse replayed = service.create(7L, request);
        assertEquals(new BigDecimal("300"), replayed.getBalanceAfter());
        assertEquals(replayed.getRecipientTxNo(), service.readBalance(8L, 2L).getTxNo());
    }

    @Test
    void simultaneousTransfersCannotSpendTheSameBalance() throws Exception {
        fundRecipient("500");
        LedgerTransferRequest first = transfer("RQ-FIRST", 1L, RECIPIENT_ACCOUNT_NO, "700");
        LedgerTransferRequest second = transfer("RQ-SECOND", 1L, RECIPIENT_ACCOUNT_NO, "700");
        List<String> states = runTogether(first, second);
        assertTrue(states.contains("committed") && states.contains("40001"), states.toString());
        LedgerTransferRequest failed = "committed".equals(states.get(0)) ? second : first;
        assertLedgerError(LedgerErrorCode.INSUFFICIENT_FUNDS, () -> service.create(7L, failed));
        assertEquals(new BigDecimal("300"), service.readBalance(7L, 1L).getBalanceAfter());
        assertEquals(new BigDecimal("1200"), service.readBalance(8L, 2L).getBalanceAfter());
    }

    @Test
    void transferAndWithdrawalCannotSpendTheSameBalance() throws Exception {
        fundRecipient("500");
        LedgerTransferRequest transfer = transfer("RQ-TRANSFER", 1L, RECIPIENT_ACCOUNT_NO, "700");
        LedgerTransferRequest withdrawal = request("RQ-WITHDRAWAL", "출금", "700");
        List<String> states = runTogether(transfer, withdrawal);
        assertTrue(states.contains("committed") && states.contains("40001"), states.toString());
        boolean transferCommitted = "committed".equals(states.get(0));
        LedgerTransferRequest failed = transferCommitted ? withdrawal : transfer;
        assertLedgerError(LedgerErrorCode.INSUFFICIENT_FUNDS, () -> service.create(7L, failed));
        assertEquals(new BigDecimal("300"), service.readBalance(7L, 1L).getBalanceAfter());
        BigDecimal expectedRecipientBalance = new BigDecimal(transferCommitted ? "1200" : "500");
        assertEquals(expectedRecipientBalance, service.readBalance(8L, 2L).getBalanceAfter());
    }

    @Test
    void transferCreditAndDepositUseFreshRecipientBalanceAfterRetry() throws Exception {
        fundRecipient("500");
        LedgerTransferRequest transfer = transfer("RQ-TRANSFER", 2L, SENDER_ACCOUNT_NO, "200");
        LedgerTransferRequest deposit = request("RQ-DEPOSIT", "입금", "300");
        List<String> states = runTogether(8L, transfer, 7L, deposit);
        assertTrue(states.contains("committed") && states.contains("40001"), states.toString());
        if ("committed".equals(states.get(0))) {
            service.create(7L, deposit);
        } else {
            service.create(8L, transfer);
        }
        assertEquals(new BigDecimal("1500"), service.readBalance(7L, 1L).getBalanceAfter());
        assertEquals(new BigDecimal("300"), service.readBalance(8L, 2L).getBalanceAfter());
    }

    @Test
    void concurrentFirstCreditsToAnEmptyAccountUseTheCommittedBalanceOnRetry() throws Exception {
        admin.update("""
                INSERT INTO ledger(tx_no, account_id, entry_type, amount, balance_after, created_at)
                VALUES ('TX-opening-3', 3, '입금', 500, 500, CURRENT_TIMESTAMP)
                """);
        LedgerTransferRequest first = transfer("RQ-FIRST-CREDIT", 1L, RECIPIENT_ACCOUNT_NO, "100");
        LedgerTransferRequest second = transfer("RQ-SECOND-CREDIT", 3L, RECIPIENT_ACCOUNT_NO, "200");

        assertEquals(BigDecimal.ZERO, service.readBalance(8L, 2L).getBalanceAfter());
        List<String> states = runTogether(7L, first, 9L, second);
        assertTrue(states.contains("committed") && states.contains("40001"), states.toString());
        LedgerEntryResponse firstResult = service.create(7L, first);
        LedgerEntryResponse secondResult = service.create(9L, second);
        assertEquals(firstResult.getTxNo(), service.create(7L, first).getTxNo());
        assertEquals(secondResult.getTxNo(), service.create(9L, second).getTxNo());
        assertEquals(new BigDecimal("300"), service.readBalance(8L, 2L).getBalanceAfter());
        assertEquals(2, service.readHistory(8L, 2L, null, 20).size());
        assertEquals(2, admin.queryForObject("SELECT COUNT(*) FROM ledger_request_link", Integer.class));
    }

    private List<String> runTogether(LedgerTransferRequest first, LedgerTransferRequest second) throws Exception {
        return runTogether(7L, first, 7L, second);
    }

    private List<String> runTogether(Long firstMemberId, LedgerTransferRequest first,
                                     Long secondMemberId, LedgerTransferRequest second) throws Exception {
        store.race = new CountDownLatch(2);
        ExecutorService threads = Executors.newFixedThreadPool(2);
        try {
            Future<String> one = threads.submit(() -> attempt(firstMemberId, first));
            Future<String> two = threads.submit(() -> attempt(secondMemberId, second));
            return List.of(one.get(15, TimeUnit.SECONDS), two.get(15, TimeUnit.SECONDS));
        } finally {
            threads.shutdownNow();
            store.race = null;
        }
    }

    private String attempt(Long memberId, LedgerTransferRequest request) {
        try {
            service.create(memberId, request);
            return "committed";
        } catch (RuntimeException exception) {
            for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
                if (cause instanceof SQLException sql) {
                    return sql.getSQLState();
                }
            }
            throw exception;
        }
    }

    private Long restriction(int account, String action, Long target) {
        return admin.queryForObject("""
                INSERT INTO restriction(record_no, account_id, action, releases_id, registered_by, approved_by, created_at)
                VALUES (?, ?, ?, ?, 'staff1', 'staff2', CURRENT_TIMESTAMP) RETURNING restriction_id
                """, Long.class, java.util.UUID.randomUUID().toString().substring(0, 20), account, action, target);
    }

    private void fundRecipient(String balance) {
        BigDecimal startingBalance = new BigDecimal(balance);
        admin.update("""
                INSERT INTO ledger(tx_no, account_id, entry_type, amount, balance_after, created_at)
                VALUES ('TX-opening-2', 2, '입금', ?, ?, CURRENT_TIMESTAMP)
                """, startingBalance, startingBalance);
    }

    private LedgerTransferRequest transfer(String number, Long accountId, String toAccountNo, String amount) {
        LedgerTransferRequest transfer = request(number, "이체", amount);
        transfer.setAccountId(accountId);
        transfer.setToAccountNo(toAccountNo);
        return transfer;
    }

    private void assertLedgerError(LedgerErrorCode expected, Runnable action) {
        assertEquals(expected, assertThrows(LedgerException.class, action::run).getErrorCode());
    }

    private LedgerTransferRequest request(String number, String type, String amount) {
        LedgerTransferRequest request = LedgerServiceTest.request(type, amount);
        request.setRequestNo(number);
        return request;
    }

    private static String url() {
        int port = Integer.parseInt(System.getenv("FINK_LEDGER_TEST_PG_PORT"));
        if (port == 5432) {
            throw new IllegalStateException("Use an isolated PostgreSQL test cluster on a different port.");
        }
        return "jdbc:postgresql://127.0.0.1:" + port + "/fink_api0201_test";
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class TestBeans {
        @Bean
        TestRequestStore testRequestStore(JdbcTemplate jdbc) {
            return new TestRequestStore(jdbc);
        }

        @Bean
        LedgerDepositVerifier testDepositVerifier() {
            return (reference, memberId, accountId, amount) -> "APPROVAL-1".equals(reference)
                    && memberId == 7L && accountId == 1L && amount.compareTo(new BigDecimal("300")) == 0 ? "ATM" : null;
        }
    }

    static class TestRequestStore extends JdbcLedgerRequestStore {
        private volatile CountDownLatch race;
        private boolean rejectInsert;

        TestRequestStore(JdbcTemplate jdbc) {
            super(jdbc);
        }

        @Override
        public Link findByRequestNo(String requestNo) {
            Link link = super.findByRequestNo(requestNo);
            CountDownLatch gate = race;
            if (gate != null) {
                gate.countDown();
                try {
                    if (!gate.await(10, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("Concurrent requests did not reach the same snapshot.");
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(e);
                }
            }
            return link;
        }

        @Override
        public void insert(Link link) {
            if (rejectInsert) {
                throw new IllegalStateException("Test request-link failure");
            }
            super.insert(link);
        }
    }
}
