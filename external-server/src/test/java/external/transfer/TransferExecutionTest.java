package external.transfer;

import external.common.exception.BusinessException;
import external.transfer.dto.LedgerPosting;
import external.transfer.dto.TransferCreateRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.transaction.TransactionSystemException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class TransferExecutionTest {
    @Test
    void evaluatedHoldPersistsBeforeClaimingDispatch() {
        TransferCreateRequest request = new TransferCreateRequest();
        request.setRequestNo("RQ-HELD");
        request.setRequestType(TransferEntity.TRANSFER);
        request.setAccountPassword("1234");
        when(journal.reserve(7L, request)).thenReturn(new TransferJournal.Reservation(null, true));
        when(journal.recordFdsFailure("RQ-HELD", TransferErrorCode.FDS_HELD)).thenReturn(TransferErrorCode.FDS_HELD);
        var held = new TransferExecution(journal, client, (member, ignored) -> {
            throw new BusinessException(TransferErrorCode.FDS_HELD);
        });
        assertEquals(TransferErrorCode.FDS_HELD,
                assertThrows(BusinessException.class, () -> held.submit(7L, request)).getErrorCode());
        verify(journal).recordFdsFailure("RQ-HELD", TransferErrorCode.FDS_HELD);
        verify(journal, never()).claimDispatch("RQ-HELD", 1);
        verify(client, never()).post(7L, request);
        verify(client, never()).readPosting(7L, request);
    }

    @ParameterizedTest
    @ValueSource(strings = {TransferEntity.WITHDRAWAL, TransferEntity.DEPOSIT})
    void directAccountTransactionDoesNotCallFds(String requestType) {
        TransferCreateRequest request = successfulLedgerRequest();
        request.setRequestType(requestType);
        TransferRiskCheck fds = mock(TransferRiskCheck.class);

        new TransferExecution(journal, client, fds).submit(7L, request);

        verifyNoInteractions(fds);
        verify(client).post(7L, request);
        verify(journal).complete(7L, posting);
    }

    @Test
    void explicitPreWriteAuthenticationFailuresReleaseOnlyTheirDispatchGeneration() {
        for (TransferErrorCode code : java.util.List.of(TransferErrorCode.ACCOUNT_PASSWORD_REQUIRED,
                TransferErrorCode.ACCOUNT_PASSWORD_MISMATCH, TransferErrorCode.ACCOUNT_PASSWORD_LOCKED,
                TransferErrorCode.ACCOUNT_AUTH_BUSY, TransferErrorCode.ACCOUNT_AUTH_UNAVAILABLE)) {
            TransferJournal j = mock(TransferJournal.class);
            LedgerClient c = mock(LedgerClient.class);
            TransferCreateRequest r = new TransferCreateRequest();
            r.setRequestNo("RQ-AUTH"); r.setAccountPassword("1234");
            when(j.reserve(7L, r)).thenReturn(new TransferJournal.Reservation(null, true, 4));
            when(j.claimDispatch("RQ-AUTH", 4)).thenReturn(true);
            when(c.post(7L, r)).thenThrow(new BusinessException(code));
            when(j.releaseAuthenticationFailure("RQ-AUTH", 4)).thenReturn(true);
            BusinessException error = assertThrows(BusinessException.class,
                    () -> new TransferExecution(j, c, (member, request) -> java.time.Instant.now().plusSeconds(300)).submit(7L, r));
            assertEquals(code, error.getErrorCode());
            verify(j, never()).rejectFirstAttempt(org.mockito.ArgumentMatchers.anyString(),
                    org.mockito.ArgumentMatchers.anyLong(), org.mockito.ArgumentMatchers.any());
            verify(j).releaseAuthenticationFailure("RQ-AUTH", 4);
        }
    }

    @Test
    void lostResponseNeverReleasesPossiblySent() {
        TransferCreateRequest r = successfulLedgerRequest();
        when(client.post(7L, r)).thenThrow(new BusinessException(TransferErrorCode.RESULT_UNCONFIRMED));
        assertThrows(BusinessException.class, () -> execution.submit(7L, r));
        verify(journal, never()).releaseAuthenticationFailure("RQ-TEST", 1);
        verify(journal, never()).rejectFirstAttempt("RQ-TEST", 1, TransferErrorCode.RESULT_UNCONFIRMED);
    }

    @Test
    void authReleaseConflictAndCommitLossStayUnconfirmed() {
        TransferCreateRequest r = successfulLedgerRequest();
        when(client.post(7L, r)).thenThrow(new BusinessException(TransferErrorCode.ACCOUNT_PASSWORD_MISMATCH));
        when(journal.releaseAuthenticationFailure("RQ-TEST", 1)).thenReturn(false);
        assertEquals(TransferErrorCode.RESULT_UNCONFIRMED,
                assertThrows(BusinessException.class, () -> execution.submit(7L, r)).getErrorCode());
        when(journal.releaseAuthenticationFailure("RQ-TEST", 1)).thenThrow(new TransactionSystemException("fixture"));
        assertEquals(TransferErrorCode.RESULT_UNCONFIRMED,
                assertThrows(BusinessException.class, () -> execution.submit(7L, r)).getErrorCode());
    }

    @Test
    void missingPasswordNeverClaimsDispatchOrCallsRiskCheck() {
        TransferCreateRequest r = new TransferCreateRequest(); r.setRequestNo("RQ-MISSING");
        r.setRequestType(TransferEntity.TRANSFER);
        when(journal.reserve(7L, r)).thenReturn(new TransferJournal.Reservation(null, true));
        TransferRiskCheck risk = mock(TransferRiskCheck.class);
        assertEquals(TransferErrorCode.ACCOUNT_PASSWORD_REQUIRED,
                assertThrows(BusinessException.class, () -> new TransferExecution(journal, client, risk).submit(7L, r)).getErrorCode());
        org.mockito.Mockito.verifyNoInteractions(client, risk);
        verify(journal, never()).claimDispatch("RQ-MISSING", 1);
    }
    private final TransferJournal journal = mock(TransferJournal.class);
    private final LedgerClient client = mock(LedgerClient.class);
    private final TransferExecution execution = new TransferExecution(journal, client,
            (member, request) -> java.time.Instant.now().plusSeconds(300));
    private final LedgerPosting posting = new LedgerPosting("RQ-TEST", null,
            new LedgerPosting.Entry(1L, "TX-TEST", null, "입금", null, null, null, null, null), null);

    @Test
    void completionTransactionFailureReturnsUnconfirmed() {
        TransferCreateRequest request = successfulLedgerRequest();
        when(journal.complete(7L, posting))
                .thenThrow(new TransactionSystemException("DB1 commit failed"));

        BusinessException error = assertThrows(BusinessException.class, () -> execution.submit(7L, request));

        assertEquals(TransferErrorCode.RESULT_UNCONFIRMED, error.getErrorCode());
    }

    @Test
    void completionKeepsExistingUnconfirmedException() {
        TransferCreateRequest request = successfulLedgerRequest();
        BusinessException original = new BusinessException(TransferErrorCode.RESULT_UNCONFIRMED);
        when(journal.complete(7L, posting)).thenThrow(original);

        assertSame(original, assertThrows(BusinessException.class, () -> execution.submit(7L, request)));
    }

    @Test
    void completionDoesNotTurnProgrammingErrorIntoRetry() {
        TransferCreateRequest request = successfulLedgerRequest();
        IllegalStateException original = new IllegalStateException("unexpected application state");
        when(journal.complete(7L, posting)).thenThrow(original);

        assertSame(original, assertThrows(IllegalStateException.class, () -> execution.submit(7L, request)));
    }

    private TransferCreateRequest successfulLedgerRequest() {
        TransferCreateRequest request = new TransferCreateRequest();
        request.setRequestNo("RQ-TEST");
        request.setAccountPassword("1234");
        when(journal.reserve(7L, request)).thenReturn(new TransferJournal.Reservation(null, true));
        when(journal.claimDispatch("RQ-TEST", 1)).thenReturn(true);
        when(client.post(7L, request)).thenReturn("TX-TEST");
        when(client.readPosting(7L, request)).thenReturn(posting);
        return request;
    }

    @Test
    void pendingRecoveryUsesOnlyCommittedResultEvenIfFdsIsUnavailable() {
        TransferCreateRequest request = new TransferCreateRequest();
        request.setRequestType(TransferEntity.TRANSFER);
        TransferRiskCheck fds = mock(TransferRiskCheck.class);
        when(journal.reserve(7L, request)).thenReturn(new TransferJournal.Reservation(null, false));
        when(client.readPosting(7L, request)).thenReturn(posting);

        new TransferExecution(journal, client, fds).submit(7L, request);

        verify(client, never()).post(7L, request);
        verify(fds, never()).requireApproval(7L, request);
        verify(journal).complete(7L, posting);
    }

    @Test
    void claimCommitFailureDoesNotCallLedger() {
        TransferCreateRequest request = new TransferCreateRequest();
        request.setRequestNo("RQ-TEST");
        request.setAccountPassword("1234");
        when(journal.reserve(7L, request)).thenReturn(new TransferJournal.Reservation(null, true));
        when(journal.claimDispatch("RQ-TEST", 1)).thenThrow(new TransactionSystemException("fixture commit failure"));

        BusinessException error = assertThrows(BusinessException.class, () -> execution.submit(7L, request));

        assertEquals(TransferErrorCode.RESULT_UNCONFIRMED, error.getErrorCode());
        verify(client, never()).post(7L, request);
        verify(client, never()).readPosting(7L, request);
    }

    @Test
    void losingClaimCanOnlyRecoverCommittedPosting() {
        TransferCreateRequest request = new TransferCreateRequest();
        request.setRequestNo("RQ-TEST");
        request.setAccountPassword("1234");
        when(journal.reserve(7L, request)).thenReturn(new TransferJournal.Reservation(null, true));
        when(journal.claimDispatch("RQ-TEST", 1)).thenReturn(false);
        when(client.readPosting(7L, request)).thenReturn(posting);

        execution.submit(7L, request);

        verify(client, never()).post(7L, request);
        verify(journal).complete(7L, posting);
    }
}
