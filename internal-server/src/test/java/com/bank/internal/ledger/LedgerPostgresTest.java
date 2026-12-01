package com.bank.internal.ledger;

import com.bank.internal.ledger.dto.LedgerEntryResponse;
import com.bank.internal.ledger.dto.LedgerTransferRequest;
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

@EnabledIfEnvironmentVariable(named = "FINK_LEDGER_TEST_PG_PORT", matches = "[0-9]{4,5}")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE,
        classes = {com.bank.internal.InternalApplication.class, LedgerPostgresTest.TestBeans.class},
        properties = {"spring.jpa.hibernate.ddl-auto=none", "spring.sql.init.mode=never"})
class LedgerPostgresTest {
    @Autowired
    private LedgerService service;
    @Autowired
    private TestRequestStore store;
    @Autowired
    private JdbcTemplate appJdbc;

    private JdbcTemplate admin;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", LedgerPostgresTest::url);
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
        registry.add("spring.datasource.username", () -> "fink_ledger_app");
        registry.add("spring.datasource.password", () -> System.getenv("FINK_LEDGER_TEST_APP_PASSWORD"));
    }

    @BeforeEach
    void prepare() {
        DriverManagerDataSource jdbc = new DriverManagerDataSource(url(), "fink_test_admin",
                System.getenv("FINK_LEDGER_TEST_ADMIN_PASSWORD"));
        ResourceDatabasePopulator schema = new ResourceDatabasePopulator(new ClassPathResource("ledger-test-schema.sql"));
        schema.setSqlScriptEncoding("UTF-8");
        schema.execute(jdbc);
        admin = new JdbcTemplate(jdbc);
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
        Long freezeId = admin.queryForObject("""
                INSERT INTO restriction(account_id, scope, action) VALUES (1, '출금', '동결')
                RETURNING restriction_id
                """, Long.class);
        admin.update("INSERT INTO restriction(account_id, scope, action) VALUES (1, '이체', '해제')");
        LedgerTransferRequest withdrawal = request("RQ-WITHDRAWAL", "출금", "500");
        assertEquals(LedgerErrorCode.WITHDRAWAL_RESTRICTED,
                assertThrows(LedgerException.class, () -> service.create(7L, withdrawal)).getErrorCode());
        admin.update("INSERT INTO restriction(account_id, scope, action, releases_id) VALUES (1, '출금', '해제', ?)",
                freezeId);
        assertEquals(new BigDecimal("500"), service.create(7L, withdrawal).getBalanceAfter());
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

    private List<String> runTogether(LedgerTransferRequest first, LedgerTransferRequest second) throws Exception {
        store.race = new CountDownLatch(2);
        ExecutorService threads = Executors.newFixedThreadPool(2);
        try {
            Future<String> one = threads.submit(() -> attempt(first));
            Future<String> two = threads.submit(() -> attempt(second));
            return List.of(one.get(15, TimeUnit.SECONDS), two.get(15, TimeUnit.SECONDS));
        } finally {
            threads.shutdownNow();
            store.race = null;
        }
    }

    private String attempt(LedgerTransferRequest request) {
        try {
            service.create(7L, request);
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

    static class TestRequestStore implements LedgerRequestStore {
        private final JdbcTemplate jdbc;
        private volatile CountDownLatch race;
        private boolean rejectInsert;

        TestRequestStore(JdbcTemplate jdbc) {
            this.jdbc = jdbc;
        }

        @Override
        public Link findByRequestNo(String requestNo) {
            List<Link> links = jdbc.query("""
                    SELECT member_id, account_id, tx_no, deposit_reference
                    FROM ledger_request_link WHERE request_no = ?
                    """, (row, index) -> new Link(requestNo, row.getLong("member_id"), row.getLong("account_id"),
                    row.getString("tx_no"), row.getString("deposit_reference")), requestNo);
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
            return links.isEmpty() ? null : links.get(0);
        }

        @Override
        public boolean hasDepositReference(String depositReference) {
            return Boolean.TRUE.equals(jdbc.queryForObject("""
                    SELECT EXISTS (SELECT 1 FROM ledger_request_link WHERE deposit_reference = ?)
                    """, Boolean.class, depositReference));
        }

        @Override
        public void insert(Link link) {
            if (rejectInsert) {
                throw new IllegalStateException("Test request-link failure");
            }
            jdbc.update("""
                    INSERT INTO ledger_request_link(request_no, member_id, account_id, tx_no, deposit_reference)
                    VALUES (?, ?, ?, ?, ?)
                    """, link.getRequestNo(), link.getMemberId(), link.getAccountId(), link.getTxNo(),
                    link.getDepositReference());
        }
    }
}
