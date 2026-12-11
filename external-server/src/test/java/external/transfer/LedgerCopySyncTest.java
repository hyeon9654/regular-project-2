package external.transfer;

import external.transfer.dto.LedgerCopyBounds;
import external.transfer.dto.LedgerPosting;
import org.junit.jupiter.api.Test;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import java.util.List;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class LedgerCopySyncTest {
    @Test void truncatedHttpPageFailsAndNextRunRestartsAtZero() {
        var builder=org.springframework.web.client.RestClient.builder();
        var server=org.springframework.test.web.client.MockRestServiceServer.bindTo(builder).build();
        var client=new LedgerClient(builder.build());
        var store=mock(LedgerCopyBatchStore.class);
        when(store.accounts(any())).thenReturn(new LedgerCopyBatchStore.Counts(1,0));
        when(store.entries(any())).thenReturn(new LedgerCopyBatchStore.Counts(1,0));
        String account="{\"accountId\":1,\"accountNo\":\"110-1\",\"memberId\":7,\"createdAt\":\"2026-12-10T00:00:00\"}";
        String entry="{\"entryId\":1,\"txNo\":\"TX-1\",\"account\":"+account
                +",\"entryType\":\"입금\",\"amount\":10,\"balanceAfter\":10,\"occurredAt\":\"2026-12-10T01:00:00\"}";
        for (boolean broken : List.of(true,false)) {
            server.expect(org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo("/internal/ledger/copies/bounds"))
                    .andRespond(org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess(
                            "{\"accountUpper\":1,\"entryUpper\":1}",org.springframework.http.MediaType.APPLICATION_JSON));
            server.expect(org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo("/internal/ledger/copies/accounts?after=0&upper=1&size=2"))
                    .andExpect(request -> assertNull(request.getHeaders().getFirst("X-Fink-Member")))
                    .andRespond(org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess(
                            "["+account+"]",org.springframework.http.MediaType.APPLICATION_JSON));
            server.expect(org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo("/internal/ledger/copies/entries?after=0&upper=1&size=2"))
                    .andRespond(org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess(
                            broken ? "[{" : "["+entry+"]",org.springframework.http.MediaType.APPLICATION_JSON));
            var result=new LedgerCopySync(client,store,2).synchronize();
            assertEquals(!broken,result.success());
            if (broken) { assertEquals(1,result.errors()); verify(store,never()).entries(any()); }
            server.verify(); server.reset();
        }
        verify(store,times(2)).accounts(any());
        verify(store).entries(any());
    }
    @Test void scheduleAndDefaultAreSafe() throws Exception {
        var schedule=LedgerCopySync.class.getMethod("synchronize").getAnnotation(Scheduled.class);
        assertEquals("0 0 0 * * *",schedule.cron());
        assertEquals("Asia/Seoul",schedule.zone());
        assertFalse(LedgerCopySync.class.getAnnotation(ConditionalOnProperty.class).matchIfMissing());
        assertThrows(IllegalArgumentException.class,()->new LedgerCopySync(null,null,501));
    }
    @Test void overlappingRunIsSkippedAndFailureReleasesGuard() throws Exception {
        var client=mock(LedgerClient.class);
        var store=mock(LedgerCopyBatchStore.class);
        var entered=new CountDownLatch(1); var release=new CountDownLatch(1);
        when(client.copyBounds()).thenAnswer(call->{ entered.countDown(); release.await(5,TimeUnit.SECONDS);
            throw new IllegalStateException("fixture unavailable"); });
        var sync=new LedgerCopySync(client,store,2);
        var pool=Executors.newSingleThreadExecutor();
        try {
            var first=pool.submit(sync::synchronize);
            assertTrue(entered.await(5,TimeUnit.SECONDS));
            assertTrue(sync.synchronize().skipped());
            release.countDown(); assertFalse(first.get(5,TimeUnit.SECONDS).success());
            doReturn(new LedgerCopyBounds(0L,0L)).when(client).copyBounds();
            assertTrue(sync.synchronize().success());
            verifyNoInteractions(store);
        } finally { release.countDown(); pool.shutdownNow(); }
    }
    @Test void failedBatchNeverAddsCommittedCounters() {
        var client=mock(LedgerClient.class); var store=mock(LedgerCopyBatchStore.class);
        when(client.copyBounds()).thenReturn(new LedgerCopyBounds(1L,0L));
        when(client.copyAccounts(0,1,2)).thenReturn(List.of(new LedgerPosting.Account(1L,"fixture",7L,java.time.LocalDateTime.now())));
        when(store.accounts(any())).thenThrow(new external.common.exception.BusinessException(TransferErrorCode.LEDGER_COPY_MISMATCH));
        var result=new LedgerCopySync(client,store,2).synchronize();
        assertFalse(result.success()); assertEquals(0,result.inserted()); assertEquals(1,result.mismatches());
        verify(store,never()).entries(any());
    }
}
