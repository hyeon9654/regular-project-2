package external.incident.explanation;

import external.common.exception.BusinessException;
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
import java.util.Base64;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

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
                System.getenv("REVIEW_TEST_PORT") + "/review_test","postgres","");
        var db = new JdbcTemplate(source);
        var storage = new ExplanationStorage(directory.toString());
        var service = new ReviewWorkflow(db, storage);
        var member = new ExplanationService(db, storage);
        var schema = Files.readString(Path.of("src/main/resources/db/init2.sql"));
        String png = signature(true);
        var file = new MockMultipartFile("file","a.png","image/png",Base64.getDecoder().decode(png.split(",")[1]));
        new TransactionTemplate(new DataSourceTransactionManager(source)).executeWithoutResult(tx -> {
            tx.setRollbackOnly();
            db.execute("""
                    CREATE TABLE public.account(account_id bigint PRIMARY KEY, member_id bigint);
                    CREATE TABLE public.transfer(request_id bigint PRIMARY KEY,account_id bigint,request_type text,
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
                    INSERT INTO public.account VALUES(1,7);
                    INSERT INTO public.transfer VALUES(1,1,'이체',30000,'2020-01-01');
                    INSERT INTO public.incident(case_no,request_id,detection_rule,risk_level,created_at)
                        VALUES('A',1,'FDS-000','고위험','2020-01-01');
                    INSERT INTO public.progress(case_id,stage,created_at) VALUES(1,'탐지','2020-01-01');
                    """);
            assertEquals("미배정", service.queue(1,false).get(0).stage());
            service.claim("A",1);
            assertThrows(BusinessException.class, () -> service.claim("A",2));
            service.request("A",1,1);
            member.submit("A",7,"지인","송금",true,List.of(file));
            service.request("A",1,service.review("A",1,false).eventId());
            assertTrue(member.casesForCustomer(7).get(0).canSubmit());
            member.submit("A",7,"지인","추가 서류",true,List.of(file));
            var ai = new ExplanationAi(db, "http://127.0.0.1:8000", "");
            long event = service.review("A",1,false).eventId();
            assertThrows(BusinessException.class, () -> ai.compare("A",1,event));
            assertThrows(BusinessException.class, () -> ai.compare("A",2,event));
            var draft = new ReviewWorkflow.Draft(service.review("A",1,false).eventId(),3,"해제","검토","일치",png);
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
        });
    }
}
