package external.transfer;

import external.transfer.dto.LedgerCopyBounds;
import external.transfer.dto.LedgerPosting;
import external.transfer.dto.CopyAsk;
import external.queue.LedgerQueue;
import external.queue.QueueTypes;
import external.common.exception.BusinessException;
import external.common.exception.InternalErrorCode;
import org.junit.jupiter.api.Test;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import java.util.List;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class LedgerCopySyncTest {
    @Test void brokenQueuePageFailsAndNextRunRestartsAtZero() {
        var queue=mock(LedgerQueue.class);                                     // 서버2 대신 큐 답을 정해 둠
        var client=new LedgerClient(queue);
        var store=mock(LedgerCopyBatchStore.class);
        when(store.accounts(any())).thenReturn(new LedgerCopyBatchStore.Counts(1,0));
        when(store.entries(any())).thenReturn(new LedgerCopyBatchStore.Counts(1,0));
        var account=new LedgerPosting.Account(1L,"110-1",7L,java.time.LocalDateTime.parse("2026-12-10T00:00:00"));
        var entry=new LedgerPosting.Entry(1L,"TX-1",account,"입금",new java.math.BigDecimal("10"),
                new java.math.BigDecimal("10"),null,null,java.time.LocalDateTime.parse("2026-12-10T01:00:00"));
        when(queue.ask(eq(QueueTypes.COPY_RANGE),isNull(),any(),eq(LedgerCopyBounds.class)))
                .thenReturn(new LedgerCopyBounds(1L,1L));
        when(queue.ask(eq(QueueTypes.COPY_ACCOUNTS),isNull(),eq(new CopyAsk(0,1,2)),eq(LedgerPosting.Account[].class)))
                .thenReturn(new LedgerPosting.Account[]{account});
        when(queue.ask(eq(QueueTypes.COPY_ENTRIES),isNull(),eq(new CopyAsk(0,1,2)),eq(LedgerPosting.Entry[].class)))
                .thenThrow(new BusinessException(InternalErrorCode.LEDGER_BAD_ANSWER))   // 첫 번째: 서버2 답이 깨짐
                .thenReturn(new LedgerPosting.Entry[]{entry});                          // 두 번째: 정상
        var broken=new LedgerCopySync(client,store,2).synchronize();
        assertFalse(broken.success()); assertEquals(1,broken.errors()); verify(store,never()).entries(any());
        var fixed=new LedgerCopySync(client,store,2).synchronize();                     // 다음 실행은 0부터 다시
        assertTrue(fixed.success());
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
