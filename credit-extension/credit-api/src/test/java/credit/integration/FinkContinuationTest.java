package credit.integration;

import java.time.*;
import java.util.*;
import java.math.BigDecimal;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Explicit simulated bank/booking fixtures; no existing bank service, money or SMS. */
class FinkContinuationTest {
    @Test void liveRejectionUsesFencedProofValidationBeforeAnyRelease(){
        var repository=mock(FinkFundingWorker.Repository.class);
        var bank=mock(FinkFundingWorker.Bank.class);
        var booking=mock(FinkFundingWorker.FencedBooking.class);
        var intent=new FinkFundingWorker.Intent(UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),7,"DRAW",new BigDecimal("500000"),"CF-expiry-test","PREPARED",1,0);
        var posting=new FinkFundingWorker.Posting(FinkFundingWorker.Outcome.REJECTED,intent.requestNo(),intent.party(),7,"DRAW",intent.amount(),null,Map.of("payload","signed-fixture"));
        when(repository.claim(any())).thenReturn(List.of(intent));when(bank.lookup(intent)).thenReturn(posting);
        new FinkFundingWorker(repository,bank,booking,i->{}).runOnce();
        verify(booking).reject(any(),eq(intent),eq(posting));
        verify(repository,never()).record(any(),any(),anyString(),any(),any(),any());
        verify(bank,never()).submit(any());
    }
    @Test void agreementContactProofRequiresCurrentOwnerAndFreshObservation(){
        var jdbc=mock(JdbcTemplate.class);var client=mock(FinkPlatformClient.class);var actor=UUID.randomUUID();
        when(jdbc.queryForObject(contains("to_regprocedure"),eq(Boolean.class))).thenReturn(true);
        when(jdbc.queryForObject(contains("fink_customer_subject"),eq(Long.class),eq(actor))).thenReturn(7L);
        var instant=Instant.parse("2026-12-27T01:00:00Z");
        var service=new FinkAgreementService(jdbc,new org.springframework.jdbc.datasource.DataSourceTransactionManager(),null,client,null,new MockEnvironment(),Clock.fixed(instant,ZoneOffset.UTC));
        when(client.snapshot(7L)).thenReturn(Map.of("memberSubject",7,"source","FINK_LIVE","memberVerified",true,"observedAt",instant.toString(),"contactVersion","a".repeat(64)));
        assertEquals("a".repeat(64),service.contact(actor));
        when(client.snapshot(7L)).thenReturn(Map.of("memberSubject",8,"source","FINK_LIVE","memberVerified",true,"observedAt",instant.toString(),"contactVersion","a".repeat(64)));
        assertThrows(credit.workflow.WorkflowFailure.class,()->service.contact(actor));
        when(client.snapshot(7L)).thenReturn(Map.of("memberSubject",7,"source","FINK_LIVE","memberVerified",true,"observedAt",instant.minusSeconds(60).toString(),"contactVersion","a".repeat(64)));
        assertThrows(credit.workflow.WorkflowFailure.class,()->service.contact(actor));
    }
    final Instant now=Instant.parse("2026-12-27T01:00:00Z");
    @Test void backchannelAndSmsAreOffWithoutConfiguration(){
        var client=new FinkPlatformClient(new MockEnvironment(),new DefaultListableBeanFactory().getBeanProvider(org.springframework.boot.ssl.SslBundles.class));
        assertThrows(credit.workflow.WorkflowFailure.class,()->client.snapshot(7));assertThrows(credit.workflow.WorkflowFailure.class,client::requireSmsReady);
    }
    @Test void readerPreservesSourceTimestampUnknownStateAndOwnDebt(){
        var client=mock(FinkPlatformClient.class);var jdbc=mock(JdbcTemplate.class);var actor=UUID.randomUUID();
        when(jdbc.queryForObject(anyString(),eq(Long.class),eq(actor))).thenReturn(7L);
        when(jdbc.queryForObject(anyString(),eq(Boolean.class),eq(actor),any())).thenReturn(true);
        when(client.snapshot(7)).thenReturn(Map.of("memberSubject",7,"memberVerified",true,"source","FINK_LIVE","observedAt",now.minusSeconds(59).toString(),"fds","CLEAR","explanation","CLEAR","accounts",List.of(Map.of("accountId",9,"accountState","UNKNOWN","frozen","CLEAR"))));
        var reader=new FinkRestrictionReader(client,jdbc,Clock.fixed(now,ZoneOffset.UTC));var result=reader.read(actor,9);
        assertEquals(now.minusSeconds(59),result.observedAt());assertEquals("UNKNOWN",result.accountState());assertEquals(FinkPlatformBoundary.State.RESTRICTED,result.delinquency());
        assertThrows(credit.workflow.WorkflowFailure.class,()->new FinkPlatformBoundary(reader,Clock.fixed(now,ZoneOffset.UTC)).requireDrawEligibility(actor,9));
        when(client.snapshot(7)).thenReturn(Map.of("memberSubject",8,"memberVerified",true,"source","FINK_LIVE","observedAt",now.toString(),"accounts",List.of()));
        assertThrows(credit.workflow.WorkflowFailure.class,()->reader.read(actor,9));
    }
    @Test void otpVerifierBindsPurposePartyApplicationAndVersions(){
        var env=new MockEnvironment().withProperty("credit.bridge.otp-pepper","isolated-unit-fixture-pepper-only-32-characters");
        var service=new FinkAgreementService(null,mock(org.springframework.jdbc.datasource.DataSourceTransactionManager.class),null,null,null,env);
        UUID actor=UUID.randomUUID(),app=UUID.randomUUID(),cv=UUID.randomUUID(),id=UUID.randomUUID();String hash=service.verifier(actor,app,cv,"TERMS",id,"123456");
        assertTrue(hash.matches("[0-9a-f]{64}"));assertNotEquals(hash,service.verifier(UUID.randomUUID(),app,cv,"TERMS",id,"123456"));assertNotEquals(hash,service.verifier(actor,app,cv,"OTHER",id,"123456"));assertNotEquals(hash,service.verifier(actor,app,UUID.randomUUID(),"TERMS",id,"123456"));
    }
    static class Memory implements FinkFundingWorker.Repository {
        final UUID id=UUID.randomUUID(),party=UUID.randomUUID(),contract=UUID.randomUUID();String state="PREPARED";int attempts,reconcileAttempts;UUID lease;int sent,booked;FinkFundingWorker.Posting remote;UUID journal;
        FinkFundingWorker.Intent intent(){return new FinkFundingWorker.Intent(id,party,contract,7,"DRAW",new BigDecimal("600000"),"CF0000000000000000000000000001",state,attempts,reconcileAttempts);}
        public synchronized List<FinkFundingWorker.Intent> claim(UUID token){if(lease!=null||Set.of("REVIEW_REQUIRED","RECONCILED").contains(state))return List.of();lease=token;if(state.equals("CREDIT_COMMITTED"))reconcileAttempts++;else attempts++;return List.of(intent());}
        public synchronized void record(UUID token,FinkFundingWorker.Intent i,String next,String ref,UUID local,String reason){if(!token.equals(lease))throw FinkFundingWorker.unavailable();state=next;if(reason!=null||Set.of("REVIEW_REQUIRED","RECONCILED").contains(state))lease=null;}
        FinkFundingWorker.Bank bank(boolean loseResponse){return new FinkFundingWorker.Bank(){public synchronized FinkFundingWorker.Posting lookup(FinkFundingWorker.Intent i){return remote==null?new FinkFundingWorker.Posting(FinkFundingWorker.Outcome.NOT_FOUND,null,null,0,null,null,null):remote;}public synchronized FinkFundingWorker.Posting submit(FinkFundingWorker.Intent i){assertEquals("REMOTE_UNKNOWN",state);sent++;remote=new FinkFundingWorker.Posting(FinkFundingWorker.Outcome.SUCCEEDED,i.requestNo(),i.party(),i.account(),i.kind(),i.amount(),"SIMULATED_BANK");if(loseResponse)throw FinkFundingWorker.unavailable();return remote;}};}
        FinkFundingWorker.Booking booking(boolean loseResponse){return new FinkFundingWorker.Booking(){public UUID lookup(FinkFundingWorker.Intent i){return journal;}public UUID apply(FinkFundingWorker.Intent i){booked++;journal=UUID.randomUUID();if(loseResponse)throw FinkFundingWorker.unavailable();return journal;}};}
    }
    @Test void lostRemoteAndLocalResponsesRecoverWithoutDuplicatePosting(){
        var m=new Memory();var worker=new FinkFundingWorker(m,m.bank(true),m.booking(true),i->{});
        worker.runOnce();assertEquals("REMOTE_UNKNOWN",m.state);worker.runOnce();assertEquals("REMOTE_CONFIRMED",m.state);worker.runOnce();assertEquals("CREDIT_COMMITTED",m.state);worker.runOnce();assertEquals("RECONCILED",m.state);assertEquals(1,m.sent);assertEquals(1,m.booked);
    }
    @Test void unknownOutcomeIsNeverBlindlyResubmitted(){
        var m=new Memory();m.state="REMOTE_UNKNOWN";var worker=new FinkFundingWorker(m,m.bank(false),m.booking(false),i->{});
        for(int n=0;n<3;n++)worker.runOnce();assertEquals("REVIEW_REQUIRED",m.state);assertEquals(0,m.sent);
    }
    @Test void concurrentWorkersSubmitOnce()throws Exception{
        var m=new Memory();var worker=new FinkFundingWorker(m,m.bank(false),m.booking(false),i->{});var pool=Executors.newFixedThreadPool(2);
        try{var a=pool.submit(worker::runOnce);var b=pool.submit(worker::runOnce);a.get();b.get();worker.runOnce();assertEquals(1,m.sent);assertEquals(1,m.booked);}finally{pool.shutdownNow();}
    }
    @Test void bankMismatchNeverBooks(){
        var m=new Memory();m.remote=new FinkFundingWorker.Posting(FinkFundingWorker.Outcome.SUCCEEDED,m.intent().requestNo(),UUID.randomUUID(),7,"DRAW",new BigDecimal("600000"),"WRONG_OWNER");
        new FinkFundingWorker(m,m.bank(false),m.booking(false),i->{}).runOnce();assertEquals("REVIEW_REQUIRED",m.state);assertEquals(0,m.booked);
    }
    @Test void reconciliationHasItsOwnBoundedRetryBudget(){var m=new Memory();m.state="CREDIT_COMMITTED";m.attempts=3;var w=new FinkFundingWorker(m,m.bank(false),m.booking(false),i->{});w.runOnce();assertEquals("CREDIT_COMMITTED",m.state);w.runOnce();w.runOnce();assertEquals("REVIEW_REQUIRED",m.state);assertEquals(0,m.sent);}
    @Test void financialBookingReceivesLeaseAndMustCommitStateItself(){
        var m=new Memory();
        FinkFundingWorker.FencedBooking booking=(token,intent,result)->{
            assertEquals(m.lease,token);assertEquals("REMOTE_CONFIRMED",m.state);
            assertEquals(intent.requestNo(),result.requestNo());m.booked++;m.journal=UUID.randomUUID();
            m.record(token,intent,"CREDIT_COMMITTED",result.reference(),m.journal,null);return m.journal;
        };
        new FinkFundingWorker(m,m.bank(false),booking,i->{}).runOnce();
        assertEquals("CREDIT_COMMITTED",m.state);assertEquals(1,m.booked);
        assertThrows(credit.workflow.WorkflowFailure.class,()->booking.apply(m.intent()));
    }
    @Test void agreementDatabaseErrorsUseSafeBusinessCodes(){var controller=new FinkAgreementController(null);var response=controller.databaseFailure(new org.springframework.dao.DataAccessResourceFailureException("internal fixture detail",new java.sql.SQLException("ERROR: CREDIT_OTP_RESEND_LIMIT\nDETAIL: private fixture")));assertEquals(422,response.getStatusCode().value());assertEquals("OTP_RESEND_LIMIT",response.getBody().get("code"));assertFalse(response.getBody().toString().contains("private fixture"));}
}
