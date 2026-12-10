package external.transfer;

import external.common.exception.BusinessException;
import external.transfer.dto.LedgerPosting;
import external.transfer.dto.TransferCreateRequest;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.TransactionSystemException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TransferExecutionTest {
    private final TransferJournal journal = mock(TransferJournal.class);
    private final LedgerClient client = mock(LedgerClient.class);
    private final TransferExecution execution = new TransferExecution(journal, client, request -> {});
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
        when(journal.reserve(7L, request)).thenReturn(new TransferJournal.Reservation(null, true));
        when(journal.claimDispatch("RQ-TEST")).thenReturn(true);
        when(client.post(7L, request)).thenReturn("TX-TEST");
        when(client.readPosting(7L, request)).thenReturn(posting);
        return request;
    }

    @Test
    void pendingRecoveryUsesOnlyCommittedResultEvenIfFdsIsUnavailable() {
        TransferCreateRequest request = new TransferCreateRequest();
        TransferRiskCheck fds = mock(TransferRiskCheck.class);
        when(journal.reserve(7L, request)).thenReturn(new TransferJournal.Reservation(null, false));
        when(client.readPosting(7L, request)).thenReturn(posting);

        new TransferExecution(journal, client, fds).submit(7L, request);

        verify(client, never()).post(7L, request);
        verify(fds, never()).requireApproval(request);
        verify(journal).complete(7L, posting);
    }

    @Test
    void claimCommitFailureDoesNotCallLedger() {
        TransferCreateRequest request = new TransferCreateRequest();
        request.setRequestNo("RQ-TEST");
        when(journal.reserve(7L, request)).thenReturn(new TransferJournal.Reservation(null, true));
        when(journal.claimDispatch("RQ-TEST")).thenThrow(new TransactionSystemException("fixture commit failure"));

        BusinessException error = assertThrows(BusinessException.class, () -> execution.submit(7L, request));

        assertEquals(TransferErrorCode.RESULT_UNCONFIRMED, error.getErrorCode());
        verify(client, never()).post(7L, request);
        verify(client, never()).readPosting(7L, request);
    }

    @Test
    void losingClaimCanOnlyRecoverCommittedPosting() {
        TransferCreateRequest request = new TransferCreateRequest();
        request.setRequestNo("RQ-TEST");
        when(journal.reserve(7L, request)).thenReturn(new TransferJournal.Reservation(null, true));
        when(journal.claimDispatch("RQ-TEST")).thenReturn(false);
        when(client.readPosting(7L, request)).thenReturn(posting);

        execution.submit(7L, request);

        verify(client, never()).post(7L, request);
        verify(journal).complete(7L, posting);
    }
}
