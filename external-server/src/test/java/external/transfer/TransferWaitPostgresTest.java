package external.transfer;

import external.common.exception.BusinessException;
import external.transfer.dto.TransferCreateRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.transaction.annotation.EnableTransactionManagement;

import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

// 비밀번호 확인만 남은 처리중 요청을 취소 · 종료하는 규칙을 실제 PostgreSQL 에서 확인한다 ( 실행기가 만든 1회용 DB 만 쓴다 )
@EnabledIfEnvironmentVariable(named = "TRANSFER_WAIT_TEST_PORT", matches = "[0-9]{4,5}")
class TransferWaitPostgresTest {
    private JdbcTemplate db;
    private TransferJournal journal;

    @Configuration
    @EnableTransactionManagement
    static class Beans {
        @Bean
        DriverManagerDataSource source() {
            return new DriverManagerDataSource("jdbc:postgresql://127.0.0.1:" + System.getenv("TRANSFER_WAIT_TEST_PORT")
                    + "/transfer_wait_test", "postgres", System.getenv().getOrDefault("TRANSFER_WAIT_TEST_PASSWORD", ""));
        }

        @Bean
        DataSourceTransactionManager transactions(DriverManagerDataSource source) {
            return new DataSourceTransactionManager(source);
        }

        @Bean
        TransferJournal journal(DriverManagerDataSource source) {
            TransferRepository repository = mock(TransferRepository.class);
            when(repository.countOwnedAccount(any(), any())).thenReturn(1L);
            return new TransferJournal(new JdbcTemplate(source), repository);
        }
    }

    @BeforeEach
    void prepare() {
        var context = new AnnotationConfigApplicationContext(Beans.class);
        db = new JdbcTemplate(context.getBean(DriverManagerDataSource.class));
        journal = context.getBean(TransferJournal.class);
        db.execute("DROP SCHEMA public CASCADE; CREATE SCHEMA public; DROP ROLE IF EXISTS fink_transfer_app; CREATE ROLE fink_transfer_app");
        var schema = new ResourceDatabasePopulator(new ClassPathResource("transfer-local-schema.sql"));
        schema.setSqlScriptEncoding("UTF-8");
        schema.execute(context.getBean(DriverManagerDataSource.class));
        db.update("INSERT INTO account VALUES (1,'110-1',7,now()),(2,'110-2',8,now())");
    }

    // 요청 한 건 : 전송 단계 , 시도 횟수 , 이상거래 결과 , 접수한 지 몇 분
    private void row(String no, long account, String stage, int attempts, String fds, int minutes) {
        db.update("INSERT INTO transfer(request_no,account_id,request_type,amount,status,created_at) VALUES (?,?,'출금',100,'처리중',LOCALTIMESTAMP-make_interval(mins=>?))", no, account, minutes);
        db.update("INSERT INTO transfer_intent(request_no,member_id,attempts,dispatch_stage,fds_failure) VALUES (?,?,?,?,?)", no, account == 1 ? 7 : 8, attempts, stage, fds);
    }

    private void incident(String no, String stage) {
        db.update("INSERT INTO incident(request_id) SELECT request_id FROM transfer WHERE request_no=?", no);
        db.update("INSERT INTO progress(case_id,stage,created_at) SELECT max(case_id),?,now() FROM incident", stage);
    }

    private String status(String no) {
        return db.queryForObject("SELECT status||'/'||COALESCE(rejection,'-')||'/'||dispatch_stage FROM transfer JOIN transfer_intent USING(request_no) WHERE request_no=?", String.class, no);
    }

    private void refused(String no) {
        String before = status(no);
        assertEquals(TransferErrorCode.CANCEL_NOT_ALLOWED, assertThrows(BusinessException.class,
                () -> journal.closeWaiting(no, TransferErrorCode.AUTH_WAIT_CANCELLED)).getErrorCode());
        assertEquals(before, status(no));
    }

    @Test
    void onlyRequestsNeverSentToTheBankCanBeCancelled() {
        row("WAIT", 1, "NOT_SENT", 2, null, 0);
        row("SENT", 1, "POSSIBLY_SENT", 1, null, 0);
        row("HELD", 1, "NOT_SENT", 1, "FDS_HELD", 0);
        row("CASE", 1, "NOT_SENT", 1, null, 0);
        incident("CASE", "탐지");
        row("FREE", 1, "NOT_SENT", 1, "FDS_HELD", 0);
        incident("FREE", "오탐종결");

        assertEquals("PASSWORD", journal.nextAction(7L, "WAIT"));
        assertEquals("CHECK", journal.nextAction(7L, "SENT"));
        assertEquals("REVIEW", journal.nextAction(7L, "HELD"));
        assertEquals("REVIEW", journal.nextAction(7L, "CASE"));
        assertEquals("RESUME", journal.nextAction(7L, "FREE"));
        assertNull(journal.nextAction(8L, "WAIT"));

        refused("SENT");
        refused("HELD");
        refused("CASE");
        refused("FREE");
        journal.closeWaiting("WAIT", TransferErrorCode.AUTH_WAIT_CANCELLED);
        assertEquals("거절/AUTH_WAIT_CANCELLED/NOT_SENT", status("WAIT"));
        assertNull(journal.nextAction(7L, "WAIT"));
        refused("WAIT");
        // 취소한 요청번호로는 다시 은행에 보낼 수 없다
        assertFalse(journal.claimDispatch("WAIT", 2));
    }

    @Test
    void onlyOldWaitingRequestsExpire() {
        row("OLD", 1, "NOT_SENT", 2, null, 31);
        row("OLD-FDS", 1, "NOT_SENT", 1, "FDS_PENDING", 40);
        row("NEW", 1, "NOT_SENT", 2, null, 5);
        row("SENT", 1, "POSSIBLY_SENT", 1, null, 600);
        row("HELD", 1, "NOT_SENT", 1, "FDS_HELD", 600);
        row("CASE", 1, "NOT_SENT", 1, null, 600);
        incident("CASE", "오탐종결");
        db.update("INSERT INTO transfer(request_no,account_id,request_type,amount,status,created_at) VALUES ('SAMPLE',1,'출금',100,'처리중',now()-interval '30 days')");

        new TransferWaitExpiry(journal, 0).closeOldRequests();
        assertEquals(7, db.queryForObject("SELECT count(*) FROM transfer WHERE status='처리중'", Integer.class));
        new TransferWaitExpiry(journal, 30).closeOldRequests();
        new TransferWaitExpiry(journal, 30).closeOldRequests();
        assertEquals("거절/AUTH_WAIT_EXPIRED/NOT_SENT", status("OLD"));
        assertEquals("거절/AUTH_WAIT_EXPIRED/NOT_SENT", status("OLD-FDS"));
        assertEquals(List.of("CASE", "HELD", "NEW", "SAMPLE", "SENT"),
                db.queryForList("SELECT request_no FROM transfer WHERE status='처리중' ORDER BY 1", String.class));
    }

    // 대출 신청 제한 : 비밀번호가 틀려 은행이 돌려보낸 요청만 세지 않는다
    @Test
    void onlyReturnedPasswordFailuresAreNotCounted() {
        row("RETURNED", 1, "NOT_SENT", 2, null, 0);
        assertEquals(0, journal.countUnsettled(7L));
        row("CHECKING", 1, "NOT_SENT", 1, null, 0);
        row("SENT", 1, "POSSIBLY_SENT", 2, null, 0);
        row("FDS", 1, "NOT_SENT", 2, "FDS_PENDING", 0);
        row("OTHER", 2, "POSSIBLY_SENT", 1, null, 0);
        assertEquals(3, journal.countUnsettled(7L));
        incident("RETURNED", "탐지");
        assertEquals(4, journal.countUnsettled(7L));
    }

    @Test
    void originalRequestIsReadOnlyByItsOwner() {
        row("MINE", 1, "NOT_SENT", 2, null, 0);
        TransferCreateRequest original = journal.original(7L, "MINE");
        assertEquals("출금", original.getRequestType());
        assertEquals(0, new BigDecimal("100").compareTo(original.getAmount()));
        assertNull(original.getAccountPassword());
        assertThrows(BusinessException.class, () -> journal.original(8L, "MINE"));
    }

    // 취소와 은행 전송이 동시에 오면 하나만 성공한다
    @Test
    void cancelAndDispatchNeverBothSucceed() throws Exception {
        var pool = Executors.newFixedThreadPool(2);
        try {
            for (int i = 0; i < 40; i++) {
                String no = "RACE-" + i;
                row(no, 1, "NOT_SENT", 2, null, 0);
                Callable<Boolean> cancel = () -> {
                    try {
                        journal.closeWaiting(no, TransferErrorCode.AUTH_WAIT_CANCELLED);
                        return true;
                    } catch (BusinessException late) {
                        return false;
                    }
                };
                var results = pool.invokeAll(List.of(cancel, () -> journal.claimDispatch(no, 2)));
                assertNotEquals(results.get(0).get(), results.get(1).get(), no);
                assertEquals(results.get(0).get() ? "거절/AUTH_WAIT_CANCELLED/NOT_SENT" : "처리중/-/POSSIBLY_SENT", status(no));
            }
        } finally {
            pool.shutdownNow();
        }
    }
}
