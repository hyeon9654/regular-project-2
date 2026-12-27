
package external.account;

import external.account.dto.AccountOpenRequest;
import external.account.dto.AccountOpenResponse;
import external.account.dto.InternalAccountRequest;
import external.account.dto.InternalAccountResponse;
import external.auth.PinCheckService;
import external.common.exception.BusinessException;
import external.idcard.FaceService;
import external.idcard.IdCardCopyService;
import external.idcard.IdCardStore;
import external.queue.BusyStore;
import external.queue.QueueTypes;
import external.transfer.LedgerClient;
import external.transfer.LedgerCopyBatchStore;
import external.transfer.dto.LedgerPosting;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AccountOpenRegressionTest {
    private static final Long MEMBER_ID = 7L;
    private static final Long ACCOUNT_ID = 123L;
    private static final String ACCOUNT_NO = "110-123";
    private static final String BUSY_KEY = "busy:OPEN_ACCOUNT:7";
    private static final LocalDateTime CREATED_AT = LocalDateTime.of(2026, 12, 1, 10, 0);
    private static final InternalAccountResponse OPENED = new InternalAccountResponse(ACCOUNT_ID, ACCOUNT_NO);
    private static final List<LedgerPosting.Account> ORIGINAL = List.of(
            new LedgerPosting.Account(ACCOUNT_ID, ACCOUNT_NO, MEMBER_ID, CREATED_AT));

    private final PinCheckService pin = mock(PinCheckService.class);
    private final PasswordEncoder encoder = mock(PasswordEncoder.class);
    private final AccountSendService sender = mock(AccountSendService.class);
    private final IdCardStore idCard = mock(IdCardStore.class);
    private final FaceService face = mock(FaceService.class);
    private final IdCardCopyService copy = mock(IdCardCopyService.class);
    private final BusyStore busy = mock(BusyStore.class);
    private final LedgerClient ledger = mock(LedgerClient.class);
    private final LedgerCopyBatchStore ledgerCopy = mock(LedgerCopyBatchStore.class);
    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final AccountService service = new AccountService(
            pin, encoder, sender, idCard, face, copy, busy, ledger, ledgerCopy, redis
    );

    @Test
    void existingOpenFlowStillChecksPinAndSendsOnlyPasswordHash() {

        prepareOpen(Optional.of(OPENED));
        var result = openAccount();

        assertEquals(ACCOUNT_NO, result.accountNo());
        assertEquals(0, result.balance());
        assertNull(result.requestId());

        verify(pin).checkPin(MEMBER_ID, "246810");

        var requestId = ArgumentCaptor.forClass(String.class);
        verify(sender).submitAccount(
                requestId.capture(),
                eq(new InternalAccountRequest(MEMBER_ID, "fixture-hash"))
        );

        verify(idCard).deleteAll(MEMBER_ID);
        verify(face).deleteDone(MEMBER_ID);
        verifyCopyBeforeFinish(requestId.getValue());
    }

    @Test
    void delayedOpenCopiesAccountBeforeReturningSuccess() {
        prepareOpen(Optional.empty());
        var pending = openAccount();
        assertNull(pending.accountNo());
        assertNotNull(pending.requestId());
        verifyNoInteractions(ledgerCopy, redis);

        when(busy.find(QueueTypes.OPEN_ACCOUNT, MEMBER_ID)).thenReturn(pending.requestId());
        when(sender.findResult(pending.requestId())).thenReturn(Optional.of(OPENED));
        var result = service.findOpen(MEMBER_ID);

        assertEquals(ACCOUNT_NO, result.accountNo());
        assertNull(result.requestId());
        verify(copy).addLateAccountId(MEMBER_ID, ACCOUNT_ID);
        verifyCopyBeforeFinish(pending.requestId());
    }

    @Test
    void copyFailureKeepsOriginalRequestAndRecoveryDoesNotSubmitAnotherOpen() {
        prepareOpen(Optional.of(OPENED));
        when(ledgerCopy.accounts(ORIGINAL))
                .thenThrow(new DataAccessResourceFailureException("fixture"))
                .thenReturn(new LedgerCopyBatchStore.Counts(1, 0));

        var pending = openAccount();
        assertNull(pending.accountNo());
        assertNotNull(pending.requestId());
        verifyNoInteractions(redis);

        when(busy.start(eq(QueueTypes.OPEN_ACCOUNT), eq(MEMBER_ID), anyString())).thenReturn(false);
        var duplicate = assertThrows(BusinessException.class, this::openAccount);
        assertEquals(AccountErrorCode.OPEN_IN_PROGRESS, duplicate.getErrorCode());
        verify(sender).submitAccount(eq(pending.requestId()), any(InternalAccountRequest.class));

        when(busy.find(QueueTypes.OPEN_ACCOUNT, MEMBER_ID)).thenReturn(pending.requestId());
        when(sender.findResult(pending.requestId())).thenReturn(Optional.of(OPENED));
        assertEquals(ACCOUNT_NO, service.findOpen(MEMBER_ID).accountNo());

        verify(sender, times(1)).submitAccount(anyString(), any(InternalAccountRequest.class));
        verify(sender).findResult(pending.requestId());
        verify(ledgerCopy, times(2)).accounts(ORIGINAL);
        verify(redis).execute(any(RedisScript.class), eq(List.of(BUSY_KEY)), eq(pending.requestId()));
    }

    @Test
    void mismatchedAccountIdentityKeepsOpenPending() {
        String requestId = "open-request";
        when(busy.find(QueueTypes.OPEN_ACCOUNT, MEMBER_ID)).thenReturn(requestId);
        when(sender.findResult(requestId)).thenReturn(Optional.of(OPENED));
        when(ledger.copyAccounts(122L, ACCOUNT_ID, 1)).thenReturn(
                List.of(new LedgerPosting.Account(124L, ACCOUNT_NO, MEMBER_ID, CREATED_AT)),
                List.of(new LedgerPosting.Account(ACCOUNT_ID, ACCOUNT_NO, 8L, CREATED_AT)),
                List.of(new LedgerPosting.Account(ACCOUNT_ID, "110-other", MEMBER_ID, CREATED_AT))
        );

        for (int attempt = 0; attempt < 3; attempt++) {
            var pending = service.findOpen(MEMBER_ID);
            assertNull(pending.accountNo());
            assertEquals(requestId, pending.requestId());
        }

        verifyNoInteractions(ledgerCopy, redis);
    }

    private void prepareOpen(Optional<InternalAccountResponse> opened) {
        when(idCard.isDone(MEMBER_ID)).thenReturn(true);
        when(face.isDone(MEMBER_ID)).thenReturn(true);
        when(copy.findReady(MEMBER_ID)).thenReturn(Optional.empty());
        when(encoder.encode("2580")).thenReturn("fixture-hash");
        when(busy.start(eq(QueueTypes.OPEN_ACCOUNT), eq(MEMBER_ID), anyString())).thenReturn(true);
        when(sender.submitAccount(anyString(), eq(new InternalAccountRequest(MEMBER_ID, "fixture-hash"))))
                .thenReturn(opened);
        when(ledger.copyAccounts(122L, ACCOUNT_ID, 1)).thenReturn(ORIGINAL);
    }

    private AccountOpenResponse openAccount() {
        return service.openAccount(MEMBER_ID, new AccountOpenRequest("246810", "2580"));
    }

    private void verifyCopyBeforeFinish(String requestId) {
        var order = inOrder(ledger, ledgerCopy, redis);
        order.verify(ledger).copyAccounts(122L, ACCOUNT_ID, 1);
        order.verify(ledgerCopy).accounts(ORIGINAL);
        order.verify(redis).execute(any(RedisScript.class), eq(List.of(BUSY_KEY)), eq(requestId));
    }
}
