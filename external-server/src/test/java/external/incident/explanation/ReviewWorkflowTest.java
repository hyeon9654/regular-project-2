package external.incident.explanation;

import external.common.exception.BusinessException;
import external.account.dto.AccountSummary;
import external.transfer.LedgerClient;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.support.TransactionTemplate;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Base64;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ReviewWorkflowTest {
    @TempDir Path directory;

    @Test
    void refusesBlankSignature() throws Exception {
        var storage = new ExplanationStorage(directory.toString());
        String blank = signature(false);
        assertThrows(BusinessException.class, () -> storage.saveSignature(blank));
        assertThrows(BusinessException.class, () -> storage.saveSignature(null));
    }

    private String signature(boolean draw) throws Exception {
        var image = new BufferedImage(80, 30, BufferedImage.TYPE_INT_ARGB);
        if (draw) for (int x=0; x<30; x++) image.setRGB(x,x,0xff101010);
        var bytes = new ByteArrayOutputStream();
        ImageIO.write(image,"png",bytes);
        return "data:image/png;base64," + Base64.getEncoder().encodeToString(bytes.toByteArray());
    }

    // 전용 빈 DB에서 테이블 생성과 모든 변경을 한 트랜잭션으로 롤백한다.
    @ParameterizedTest
    @ValueSource(strings={"해제","동결유지"})
    @EnabledIfEnvironmentVariable(named="REVIEW_TEST_PORT", matches="[0-9]+")
    void reviewAndRevision(String action) throws Exception {
        var source = new DriverManagerDataSource("jdbc:postgresql://127.0.0.1:" +
                System.getenv("REVIEW_TEST_PORT") + "/review_test",
                System.getenv().getOrDefault("REVIEW_TEST_USER", "postgres"),
                System.getenv().getOrDefault("REVIEW_TEST_PASSWORD", ""));
        var db = new JdbcTemplate(source);
        var storage = new ExplanationStorage(directory.toString());
        var analysis = mock(ExplanationAnalysis.class);
        var states = new java.util.HashMap<Long, ExplanationAnalysis.Summary>();
        doAnswer(call -> {
            long id = call.getArgument(0);
            states.put(id, new ExplanationAnalysis.Summary(id, "QUEUED", null, null));
            return null;
        }).when(analysis).enqueueAfterCommit(anyLong());
        doAnswer(call -> {
            long id = call.getArgument(0);
            states.put(id, new ExplanationAnalysis.Summary(id, "QUEUED", null, null));
            return null;
        }).when(analysis).retry(anyLong());
        when(analysis.latest(nullable(Long.class))).thenAnswer(call -> states.get(call.getArgument(0)));
        when(analysis.active(nullable(Long.class))).thenAnswer(call -> {
            var state = states.get(call.getArgument(0));
            return state != null && "QUEUED".equals(state.status());
        });
        var ledger = mock(LedgerClient.class);
        when(ledger.accounts(7L)).thenReturn(List.of(new AccountSummary(1L, "110-1", true)));
        var manager = new DataSourceTransactionManager(source);
        var restrictionQueue = mock(RestrictionQueue.class);
        var dispatch = new RestrictionDispatch(db, restrictionQueue, manager, "2020-01-01T00:00:00");
        var service = new ReviewWorkflow(db, storage, analysis, Optional.of(ledger), dispatch);
        var member = new ExplanationService(db, storage, analysis);
        var schema = Files.readString(Path.of("src/main/resources/db/init2.sql"));
        String png = signature(true);
        var file = new MockMultipartFile("file","a.png","image/png",Base64.getDecoder().decode(png.split(",")[1]));
        new TransactionTemplate(manager).executeWithoutResult(tx -> {
            tx.setRollbackOnly();
            db.execute("""
                    CREATE TABLE public.account(account_id bigint PRIMARY KEY, member_id bigint);
                    CREATE TABLE public.transfer(request_id bigint PRIMARY KEY,account_id bigint,request_no text,request_type text,
                        amount numeric,created_at timestamp);
                    CREATE TABLE public.ledger(entry_id bigint PRIMARY KEY);
                    """);
            db.execute(schema.substring(schema.indexOf("CREATE TABLE public.incident ("),schema.indexOf("-- 직원 테이블")));
            db.execute(schema.substring(schema.indexOf("CREATE TABLE public.employee ("),schema.indexOf("-- 가상 직원")));
            db.execute("""
                    INSERT INTO public.employee(employee_no,name,phone,pw_hash)
                        SELECT id::text,'직원'||id,'000','test' FROM generate_series(1,4) AS id;
                    INSERT INTO public.role(employee_id,version,role,valid_from)
                        SELECT employee_id,1,CASE WHEN employee_id<3 THEN '사원' ELSE '팀장' END,'2020-01-01' FROM public.employee;
                    INSERT INTO public.employee(employee_no,name,phone,pw_hash) VALUES('00000001','시스템','','!');
                    INSERT INTO public.account VALUES(1,7);
                    INSERT INTO public.transfer VALUES(1,1,'RQ-1','이체',30000,'2020-01-01');
                    INSERT INTO public.incident(case_no,request_id,detection_rule,risk_level,created_at)
                        VALUES('A',1,'FDS-000','고위험','2020-01-01');
                    INSERT INTO public.progress(case_id,stage,created_at) VALUES(1,'탐지','2020-01-01');
                    """);
            assertEquals("미배정", service.queue(1,false).get(0).stage());
            service.claim("A",1);
            assertEquals(Boolean.TRUE, service.review("A",1,false).frozen());
            assertThrows(BusinessException.class, () -> service.claim("A",2));
            service.request("A",1,1);
            member.submit("A",7,"지인","송금",true,List.of(file));
            assertEquals("QUEUED", member.casesForCustomer(7).get(0).analysisStatus());
            assertThrows(BusinessException.class, () -> service.request("A",1,service.review("A",1,false).eventId()));
            failAnalyses(states);
            service.request("A",1,service.review("A",1,false).eventId());
            assertTrue(member.casesForCustomer(7).get(0).canSubmit());
            member.submit("A",7,"지인","추가 서류",true,List.of(file));
            long event = service.review("A",1,false).eventId();
            assertThrows(BusinessException.class, () -> service.retryAnalysis("A",1,event));
            assertThrows(BusinessException.class, () -> service.retryAnalysis("A",2,event));
            failAnalyses(states);
            service.retryAnalysis("A",1,event);
            assertEquals("QUEUED", service.review("A",1,false).analysis().status());
            var draft = new ReviewWorkflow.Draft(event,3,action,"검토","일치",png);
            assertThrows(BusinessException.class, () -> service.submit("A",1,draft));
            failAnalyses(states);
            assertThrows(BusinessException.class, () -> service.submit("A",2,draft));
            service.submit("A",1,draft);
            assertThrows(BusinessException.class, () -> service.submit("A",1,draft));
            assertEquals(1,service.queue(3,true).size());
            assertEquals(2,member.filesForReview("A",3).size());
            assertTrue(member.filesForReview("A",4).isEmpty());
            long id = service.review("A",3,true).report().id();
            var approve = new ReviewWorkflow.Decision(true,null,png);
            assertThrows(BusinessException.class, () -> service.decide("A",4,id,approve));
            assertThrows(BusinessException.class, () -> service.decide("A",1,id,approve));
            assertThrows(BusinessException.class, () -> service.decide("A",3,id,new ReviewWorkflow.Decision(false," ",png)));
            service.decide("A",3,id,new ReviewWorkflow.Decision(false,"재검토",png));
            assertThrows(BusinessException.class, () -> service.submit("A",1,draft));
            if ("동결유지".equals(action)) {
                var rejected = service.review("A",1,false);
                assertTrue(rejected.resubmissionRequested());
                assertThrows(BusinessException.class, () -> service.submit("A",1,
                        new ReviewWorkflow.Draft(rejected.eventId(),3,action,"수정","일치",png)));
                service.request("A",1,rejected.eventId());
                member.submit("A",7,"지인","재소명 서류",true,List.of(file));
                failAnalyses(states);
            } else {
                assertFalse(service.review("A",1,false).resubmissionRequested());
            }
            service.submit("A",1,new ReviewWorkflow.Draft(service.review("A",1,false).eventId(),3,
                    action,"수정","일치",png));
            var second = service.review("A",3,true).report();
            assertEquals(2,second.version());
            assertEquals("일치",second.verdict());
            assertThrows(BusinessException.class, () -> service.decide("A",3,id,approve));
            service.decide("A",3,second.id(),approve);
            assertThrows(BusinessException.class, () -> service.decide("A",3,second.id(),approve));
            assertEquals("승인",service.review("A",1,false).report().status());
            assertTrue(service.queue(3,true).isEmpty());
            String expected = action.equals("해제") ? "해제승인·처리대기" : "동결유지";
            assertEquals(expected,member.casesForCustomer(7).get(0).stage());
            assertEquals(expected,service.queue(1,false).get(0).stage());
            assertTrue(member.filesForReview("A",3).isEmpty());
            assertEquals(0,db.queryForObject("SELECT count(*) FROM public.progress WHERE stage='동결해제'",Integer.class));
            if ("해제".equals(action)) {
                String command = "RL-" + second.id();
                var date = LocalDateTime.now(ZoneId.of("Asia/Seoul"));
                when(restrictionQueue.restrictionResult(7L, command)).thenReturn(Optional.of(new RestrictionQueue.RestrictionResult(
                        new RestrictionQueue.Restriction(9L, command, 1L, "해제", "A", 8L, "1", "3", date), false)));
                dispatch.dispatch();
                assertEquals("동결해제", member.casesForCustomer(7).get(0).stage());
                assertEquals(1, db.queryForObject("SELECT count(*) FROM public.progress WHERE stage='동결해제'", Integer.class));
                dispatch.dispatch();
                verify(restrictionQueue).restrictionResult(7L, command);
            }

            db.update("UPDATE public.incident SET deadline='2020-01-02' WHERE case_no='A'");
            db.update("INSERT INTO public.progress(case_id,stage,created_at) VALUES (1,'소명요청',?)",
                    LocalDateTime.now(ZoneId.of("Asia/Seoul")));
            var deadlines = new ExplanationDeadline(db);
            deadlines.recordExpiredRequests();
            deadlines.recordExpiredRequests();
            assertEquals(1, db.queryForObject("SELECT count(*) FROM public.progress WHERE stage='기한초과'", Integer.class));
            assertEquals(1, db.queryForObject("SELECT count(*) FROM public.notification WHERE title LIKE '소명 제출 기한%'", Integer.class));
            assertEquals(0, db.queryForObject("SELECT count(*) FROM public.progress WHERE stage='동결'", Integer.class));
            db.update("UPDATE public.incident SET assignee_id=NULL WHERE case_no='A'");
            assertEquals("미배정", service.queue(2,false).get(0).stage());
            service.claim("A",2);
            assertEquals("기한초과", service.review("A",2,false).stage());
            long expired = service.review("A",2,false).eventId();
            assertThrows(BusinessException.class, () -> service.request("A",2,expired));
            when(restrictionQueue.applyRestriction(eq(7L), startsWith("EX-"), any()))
                    .thenThrow(new IllegalStateException("response lost"))
                    .thenReturn(new RestrictionQueue.RestrictionResult(new RestrictionQueue.Restriction(10L, "EX-TEST",
                            1L, "동결", "A", null, "00000001", "00000002", LocalDateTime.now()), true));
            dispatch.dispatch();
            assertEquals("기한초과", service.review("A",2,false).stage());
            dispatch.dispatch();
            dispatch.dispatch();
            assertEquals("동결", service.review("A",2,false).stage());
            assertEquals("00000001", db.queryForObject("""
                    SELECT e.employee_no FROM public.progress p JOIN public.employee e ON e.employee_id=p.actor_id
                    WHERE p.stage='동결'
                    """, String.class));
            assertEquals(1, db.queryForObject("SELECT count(*) FROM public.notification WHERE title='계좌 동결 · A'", Integer.class));
            verify(restrictionQueue, times(2)).applyRestriction(eq(7L), startsWith("EX-"), any());
        });
    }

    private void failAnalyses(java.util.Map<Long, ExplanationAnalysis.Summary> states) {
        states.replaceAll((id, state) -> new ExplanationAnalysis.Summary(id, "FAILED", null, null));
    }
}
