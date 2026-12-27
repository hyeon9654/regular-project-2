package external.credit;

import external.account.dto.AccountSummary;
import external.incident.IncidentRepository;
import external.member.dto.MyInfoResponse;
import external.queue.*;
import external.security.SecurityConfig;
import external.transfer.LedgerClient;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.context.annotation.*;
import org.springframework.mock.web.MockServletContext;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;

/** Existing signed JWT filter; queue/account/DB1 dependencies mocked. No team Redis/DB or SMS. */
class CreditPlatformSnapshotIntegrationTest {
    @Configuration static class Fixture {
        @Bean LedgerClient ledger(){return mock(LedgerClient.class);}
        @Bean LedgerQueue queue(){return mock(LedgerQueue.class);}
        @Bean IncidentRepository incidents(){return mock(IncidentRepository.class);}
        @Bean CreditPlatformSnapshotService snapshot(LedgerClient l,LedgerQueue q,IncidentRepository i){return new CreditPlatformSnapshotService(Optional.of(l),Optional.of(q),Optional.of(i));}
        @Bean CreditPlatformSnapshotController snapshotController(CreditIdentityController i,CreditIdentityClient c,CreditPlatformSnapshotService p){return new CreditPlatformSnapshotController(i,c,p);}
    }
    AnnotationConfigWebApplicationContext context;MockMvc mvc;CreditPlatformSnapshotService service;LedgerClient ledger;IncidentRepository incidents;LedgerQueue queue;CreditIdentityClient client;
    IncidentRepository.CreditRestrictionSummary summary;
    @BeforeEach void setup(){
        context=new AnnotationConfigWebApplicationContext();context.setServletContext(new MockServletContext());context.register(CreditIdentityIntegrationTest.Fixture.class,Fixture.class,SecurityConfig.class);context.refresh();
        mvc=MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();service=context.getBean(CreditPlatformSnapshotService.class);ledger=context.getBean(LedgerClient.class);incidents=context.getBean(IncidentRepository.class);queue=context.getBean(LedgerQueue.class);client=context.getBean(CreditIdentityClient.class);
        when(queue.ask(eq(QueueTypes.FIND_PROFILE),eq(7L),isNull(),eq(MyInfoResponse.class))).thenReturn(new MyInfoResponse("fixture-member","fixture name",null,null,null));
        when(ledger.accounts(7L)).thenReturn(List.of(new AccountSummary(11L,"110-000-000001",false)));
        summary=mock(IncidentRepository.CreditRestrictionSummary.class);when(summary.getOwnedAccountCount()).thenReturn(1L);when(summary.getOwnedAccountIds()).thenReturn("11");when(summary.getMissingStageCount()).thenReturn(0L);when(summary.getUnresolvedCount()).thenReturn(0L);when(summary.getPendingCount()).thenReturn(0L);when(incidents.creditRestrictions(7L)).thenReturn(summary);
    }
    @AfterEach void close(){context.close();}
    String token(){return new CreditIdentityIntegrationTest().jwt("CUSTOMER",7,false);}
    @Test void existingReadsAreUsedButMissingLifecycleIsNeverActive(){
        var s=service.read(7);assertEquals("CLEAR",s.fds());assertEquals("UNKNOWN",s.accounts().get(0).accountState());assertEquals("CLEAR",s.accounts().get(0).frozen());
        verify(queue).ask(QueueTypes.FIND_PROFILE,7L,null,MyInfoResponse.class);verify(ledger).accounts(7L);verify(incidents).creditRestrictions(7L);
    }
    @Test void incompleteReplicaAndMissingProgressFailClosed(){
        when(summary.getOwnedAccountIds()).thenReturn("12");assertEquals("UNKNOWN",service.read(7).fds());
        when(summary.getOwnedAccountIds()).thenReturn("11");when(summary.getMissingStageCount()).thenReturn(1L);assertEquals("UNKNOWN",service.read(7).explanation());
    }
    @Test void unresolvedCasePendingTransferAndFreezeArePreserved(){
        when(summary.getUnresolvedCount()).thenReturn(1L);assertEquals("RESTRICTED",service.read(7).explanation());
        when(summary.getUnresolvedCount()).thenReturn(0L);when(summary.getPendingCount()).thenReturn(1L);assertEquals("RESTRICTED",service.read(7).fds());
        when(ledger.accounts(7L)).thenReturn(List.of(new AccountSummary(11L,"110-000-000001",true)));assertEquals("FROZEN",service.read(7).accounts().get(0).accountState());
    }
    @Test void missingAccountIsEmptyAndDependenciesNeverInventNormal(){
        when(ledger.accounts(7L)).thenReturn(List.of());when(summary.getOwnedAccountCount()).thenReturn(0L);when(summary.getOwnedAccountIds()).thenReturn(null);assertTrue(service.read(7).accounts().isEmpty());
        when(incidents.creditRestrictions(7L)).thenThrow(new IllegalStateException());assertEquals(503,assertThrows(CreditIdentityClient.Failure.class,()->service.read(7)).status);
        assertEquals(503,assertThrows(CreditIdentityClient.Failure.class,()->new CreditPlatformSnapshotService(Optional.empty(),Optional.empty(),Optional.empty()).read(7)).status);
    }
    @Test void snapshotUsesAuthenticatedSubjectNotHeaders()throws Exception{
        mvc.perform(get("/api/customer/credit/platform").header("Authorization","Bearer "+token()).header("X-Fink-Subject","999"))
          .andExpect(status().isOk()).andExpect(jsonPath("$.memberSubject").value(7)).andExpect(jsonPath("$.accounts[0].accountState").value("UNKNOWN"));
        verify(ledger,never()).accounts(999L);
        mvc.perform(get("/api/customer/credit/platform").header("Authorization","Bearer "+new CreditIdentityIntegrationTest().jwt("STAFF",8,false))).andExpect(status().isForbidden());
    }
    @Test void applicationForwardsOnlyServerSnapshotAndRejectsOtherAccount()throws Exception{
        when(client.finance(any(),eq(CreditIdentityClient.Operation.APPLY),isNull(),any())).thenReturn(Map.of("status","SUBMITTED"));
        mvc.perform(post("/api/customer/credit/applications").header("Authorization","Bearer "+token()).contentType("application/json")
          .content("{\"requestedLimit\":500000,\"paymentDay\":10,\"accountId\":11,\"snapshot\":{\"memberSubject\":999,\"fds\":\"CLEAR\"}}"))
          .andExpect(status().isOk());
        verify(client).finance(argThat(s->s.id()==7),eq(CreditIdentityClient.Operation.APPLY),isNull(),argThat(b->b.get("snapshot") instanceof CreditPlatformSnapshotService.Snapshot s&&s.memberSubject()==7&&s.accounts().get(0).accountState().equals("UNKNOWN")));
        reset(client);
        mvc.perform(post("/api/customer/credit/applications").header("Authorization","Bearer "+token()).contentType("application/json").content("{\"requestedLimit\":500000,\"paymentDay\":10,\"accountId\":999}"))
          .andExpect(status().isNotFound());verifyNoInteractions(client);
    }
}
