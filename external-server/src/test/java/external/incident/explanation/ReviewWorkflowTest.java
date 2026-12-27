package external.incident.explanation;

import external.common.exception.BusinessException;
import external.account.dto.AccountSummary;
import external.transfer.LedgerClient;
import external.transfer.TransferJournal;
import external.transfer.TransferRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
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
    @CsvSource({"해제,true", "해제,false", "동결유지,false"})
    @EnabledIfEnvironmentVariable(named="REVIEW_TEST_PORT", matches="[0-9]+")
    void reviewAndRevision(String action, boolean hadFreeze) throws Exception {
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
        var service = new ReviewWorkflow(db, storage, analysis, Optional.of(ledger));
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
            assertEquals("탐지", member.casesForCustomer(7).get(0).stage());
            assertTrue(member.casesForCustomer(7).get(0).canSubmit());
            assertThrows(BusinessException.class, () -> service.request("A",1,1));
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
            assertEquals(List.of(id), service.reports(1,false).stream().map(ReviewWorkflow.ReportItem::id).toList());
            assertEquals(List.of(id), service.reports(3,true).stream().map(ReviewWorkflow.ReportItem::id).toList());
            assertTrue(service.reports(2,false).isEmpty());
            assertTrue(service.reports(4,true).isEmpty());
            assertEquals(external.common.exception.CommonErrorCode.NOT_FOUND,
                    assertThrows(BusinessException.class, () -> service.report(id,2,false)).getErrorCode());
            assertEquals(external.common.exception.CommonErrorCode.NOT_FOUND,
                    assertThrows(BusinessException.class, () -> service.report(id,4,true)).getErrorCode());
            assertEquals(external.common.exception.CommonErrorCode.FORBIDDEN,
                    assertThrows(BusinessException.class, () -> service.report(id,1,true)).getErrorCode());
            assertEquals("대기", service.report(id,1,false).report().status());
            assertEquals(service.report(id,1,false), service.report(id,3,true));
            var approve = new ReviewWorkflow.Decision(true,null,png);
            assertThrows(BusinessException.class, () -> service.decide("A",4,id,approve));
            assertThrows(BusinessException.class, () -> service.decide("A",1,id,approve));
            assertThrows(BusinessException.class, () -> service.decide("A",3,id,new ReviewWorkflow.Decision(false," ",png)));
            service.decide("A",3,id,new ReviewWorkflow.Decision(false,"재검토",png));
            assertTrue(service.report(id,1,false).revisionAvailable());
            assertFalse(service.report(id,3,true).revisionAvailable());
            assertEquals("동결유지", service.review("A",1,false).stage());
            assertTrue(service.queue(1,false).get(0).needsRevision());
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
                var rejected = service.review("A",1,false);
                assertFalse(rejected.resubmissionRequested());
                assertTrue(rejected.canRequest());
                assertEquals(rejected.eventId(), service.report(id,1,false).resubmissionEventId());
                assertNull(service.report(id,3,true).resubmissionEventId());
                if (!hadFreeze) {
                    service.request("A",1,rejected.eventId());
                    assertEquals("재소명요청", service.review("A",1,false).stage());
                    assertNull(service.report(id,1,false).resubmissionEventId());
                    assertThrows(BusinessException.class, () -> service.request("A",1,rejected.eventId()));
                    member.submit("A",7,"지인","재소명 서류",true,List.of(file));
                    failAnalyses(states);
                }
            }
            if (hadFreeze) db.update("""
                    INSERT INTO public.progress(case_id,stage,actor_id,created_at) VALUES (1,'동결',1,'2020-01-02')
                    """);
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
            assertEquals(List.of(second.id(), id), service.reports(3,true).stream()
                    .map(ReviewWorkflow.ReportItem::id).toList());
            var history = service.report(id,3,true);
            assertFalse(service.report(id,1,false).revisionAvailable());
            assertEquals("A", history.report().caseNo());
            assertEquals(1, history.report().version());
            assertEquals("반려", history.report().status());
            assertEquals("검토", history.opinion());
            assertEquals("재검토", history.comment());
            assertNotNull(history.report().decidedAt());
            assertEquals("승인", service.report(second.id(),1,false).report().status());
            String expected = hadFreeze ? "해제승인·처리대기" : action.equals("해제") ? "홀딩해제" : "동결유지";
            assertEquals(expected,member.casesForCustomer(7).get(0).stage());
            assertEquals(expected,service.queue(1,false).get(0).stage());
            assertTrue(member.filesForReview("A",3).isEmpty());
            assertEquals(0,db.queryForObject("SELECT count(*) FROM public.progress WHERE stage='동결해제'",Integer.class));
            if (hadFreeze) {
                String command = "RL-" + second.id();
                var date = LocalDateTime.now(ZoneId.of("Asia/Seoul"));
                when(restrictionQueue.restrictionResult(7L, command)).thenReturn(Optional.of(new RestrictionQueue.RestrictionResult(
                        new RestrictionQueue.Restriction(9L, command, 1L, "해제", "A", 8L, "1", "3", date), false)));
                dispatch.dispatch();
                assertEquals("동결해제", member.casesForCustomer(7).get(0).stage());
                dispatch.dispatch();
                verify(restrictionQueue).restrictionResult(7L, command);
            }
            db.execute("""
                    INSERT INTO public.transfer VALUES(2,1,'RQ-2','이체',30000,'2020-01-01');
                    INSERT INTO public.incident(case_no,request_id,detection_rule,risk_level,created_at,deadline)
                        VALUES('B',2,'FDS-000','고위험','2020-01-01','2020-01-02');
                    INSERT INTO public.progress(case_id,stage,created_at) VALUES(2,'탐지','2020-01-01');
                    """);
            assertEquals(0, db.queryForObject("SELECT count(*) FROM public.progress WHERE case_id=2 AND stage='동결'", Integer.class));
            assertEquals("미배정", service.queue(2,false).get(0).stage());
            service.claim("B",2);
            assertEquals("탐지", service.review("B",2,false).stage());
            long expired = service.review("B",2,false).eventId();
            assertThrows(BusinessException.class, () -> service.request("B",2,expired));
            assertThrows(BusinessException.class, () -> member.submit("B",7,"지인","기한 만료",true,List.of(file)));
            when(restrictionQueue.applyRestriction(eq(7L), startsWith("EX-"), any()))
                    .thenThrow(new IllegalStateException("response lost"))
                    .thenReturn(new RestrictionQueue.RestrictionResult(new RestrictionQueue.Restriction(10L, "EX-TEST",
                            1L, "동결", "B", null, "00000001", "00000002", LocalDateTime.now()), true));
            dispatch.dispatch();
            assertEquals("탐지", service.review("B",2,false).stage());
            dispatch.dispatch();
            dispatch.dispatch();
            assertEquals("동결", service.review("B",2,false).stage());
            assertTrue(service.review("B",2,false).deadlineFreeze());
            assertTrue(service.queue(2,false).stream().anyMatch(item -> item.caseNo().equals("B") && item.deadlineFreeze()));
            long frozenEvent = service.review("B",2,false).eventId();
            assertEquals(external.common.exception.CommonErrorCode.FORBIDDEN,
                    assertThrows(BusinessException.class, () -> service.request("B",3,frozenEvent)).getErrorCode());
            assertEquals("00000001", db.queryForObject("""
                    SELECT e.employee_no FROM public.progress p JOIN public.employee e ON e.employee_id=p.actor_id
                    WHERE p.case_id=2 AND p.stage='동결'
                    """, String.class));
            assertEquals(1, db.queryForObject("SELECT count(*) FROM public.notification WHERE title='계좌 동결 · B'", Integer.class));
            verify(restrictionQueue, times(2)).applyRestriction(eq(7L), startsWith("EX-"), any());

            assertTrue(service.review("B",2,false).canRequest());
            assertThrows(BusinessException.class, () -> member.submit("B",7,"지인","직원 요청 전",true,List.of(file)));
            assertEquals(0, db.queryForObject("SELECT count(*) FROM public.notification WHERE title='재소명요청 · B'", Integer.class));
            service.request("B",2,service.review("B",2,false).eventId());
            assertEquals("재소명요청", service.review("B",2,false).stage());
            db.update("UPDATE public.incident SET deadline='2020-01-02' WHERE case_no='B'");
            dispatch.dispatch();
            assertEquals("재소명요청", service.review("B",2,false).stage());
            verify(restrictionQueue, times(2)).applyRestriction(eq(7L), startsWith("EX-"), any());
            service.request("B",2,service.review("B",2,false).eventId());
            member.submit("B",7,"지인","고객 요청 후 제출",true,List.of(file));
            failAnalyses(states);
            service.submit("B",2,new ReviewWorkflow.Draft(service.review("B",2,false).eventId(),3,
                    "동결유지","계좌 동결 유지","확인불가",png));
            service.decide("B",3,service.review("B",3,true).report().id(),new ReviewWorkflow.Decision(true,null,png));
            assertEquals("동결유지", service.review("B",2,false).stage());
            var approved = service.review("B",2,false).report();
            assertEquals("2", approved.authorNo());
            assertEquals("3", approved.leaderNo());
            assertNotNull(approved.draftedAt());
            assertNotNull(approved.decidedAt());
            service.request("B",2,service.review("B",2,false).eventId());
            member.submit("B",7,"지인","재심사 증빙",true,List.of(file));
            failAnalyses(states);
            service.submit("B",2,new ReviewWorkflow.Draft(service.review("B",2,false).eventId(),3,
                    "해제","추가 증빙으로 거래 목적 확인","일치",png));
            var reopened = service.review("B",3,true).report();
            assertEquals(2, reopened.version());
            service.decide("B",3,reopened.id(),new ReviewWorkflow.Decision(true,null,png));
            assertEquals("상신", service.review("B",2,false).stage());
            String releaseCommand = "RL-" + Long.toString(reopened.id(), 36).toUpperCase(java.util.Locale.ROOT);
            when(restrictionQueue.restrictionResult(7L, releaseCommand)).thenReturn(Optional.of(
                    new RestrictionQueue.RestrictionResult(new RestrictionQueue.Restriction(11L, releaseCommand,
                            1L, "해제", "B", 10L, "2", "3", LocalDateTime.now()), false)));
            dispatch.dispatch();
            assertEquals("동결해제", service.review("B",2,false).stage());

            db.execute("""
                    INSERT INTO public.transfer VALUES(3,1,'RQ-3','이체',30000,'2020-01-01');
                    INSERT INTO public.incident(case_no,request_id,detection_rule,risk_level,created_at,assignee_id)
                        VALUES('C',3,'FDS-000','저위험','2020-01-01',1);
                    INSERT INTO public.progress(case_id,stage,created_at) VALUES(3,'탐지','2020-01-01');
                    CREATE TABLE public.transfer_intent(request_no text PRIMARY KEY, dispatch_stage text,
                        rejection text, fds_failure text, attempts bigint);
                    INSERT INTO public.transfer_intent VALUES('RQ-3','NOT_SENT',NULL,'FDS_HELD',1);
                    """);
            assertFalse(member.casesForCustomer(7).stream().filter(i -> i.caseNo().equals("C")).findFirst().orElseThrow().canSubmit());
            var journal = new TransferJournal(db, mock(TransferRepository.class));
            assertThrows(BusinessException.class, () -> journal.claimDispatch("RQ-3",1));
            long lowRisk = service.review("C",1,false).eventId();
            assertThrows(BusinessException.class, () -> service.closeFalsePositive("C",2,lowRisk));
            service.closeFalsePositive("C",1,lowRisk);
            assertEquals("오탐종결", service.review("C",1,false).stage());
            assertThrows(BusinessException.class, () -> service.closeFalsePositive("C",1,lowRisk));
            assertTrue(journal.claimDispatch("RQ-3",1));
            assertFalse(journal.claimDispatch("RQ-3",1));
        });
    }

    private void failAnalyses(java.util.Map<Long, ExplanationAnalysis.Summary> states) {
        states.replaceAll((id, state) -> new ExplanationAnalysis.Summary(id, "FAILED", null, null));
    }
}
