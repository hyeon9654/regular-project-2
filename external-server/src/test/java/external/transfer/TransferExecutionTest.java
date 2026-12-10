package external.transfer;

import external.common.exception.BusinessException;
import external.transfer.dto.TransferCreateRequest;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.TransactionSystemException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class TransferExecutionTest {
    private final TransferJournal journal = mock(TransferJournal.class);
    private final LedgerClient client = mock(LedgerClient.class);
    private final TransferExecution execution = new TransferExecution(journal, client, request -> {});

    @Test
    void completionTransactionFailureReturnsUnconfirmed() {
        TransferCreateRequest request = successfulLedgerRequest();
        when(journal.complete(7L, "RQ-TEST", "TX-TEST"))
                .thenThrow(new TransactionSystemException("DB1 commit failed"));

        BusinessException error = assertThrows(BusinessException.class, () -> execution.submit(7L, request));

        assertEquals(TransferErrorCode.RESULT_UNCONFIRMED, error.getErrorCode());
    }

    @Test
    void completionKeepsExistingUnconfirmedException() {
        TransferCreateRequest request = successfulLedgerRequest();
        BusinessException original = new BusinessException(TransferErrorCode.RESULT_UNCONFIRMED);
        when(journal.complete(7L, "RQ-TEST", "TX-TEST")).thenThrow(original);

        assertSame(original, assertThrows(BusinessException.class, () -> execution.submit(7L, request)));
    }

    @Test
    void completionDoesNotTurnProgrammingErrorIntoRetry() {
        TransferCreateRequest request = successfulLedgerRequest();
        IllegalStateException original = new IllegalStateException("unexpected application state");
        when(journal.complete(7L, "RQ-TEST", "TX-TEST")).thenThrow(original);

        assertSame(original, assertThrows(IllegalStateException.class, () -> execution.submit(7L, request)));
    }

    private TransferCreateRequest successfulLedgerRequest() {
        TransferCreateRequest request = new TransferCreateRequest();
        request.setRequestNo("RQ-TEST");
        when(journal.reserve(7L, request)).thenReturn(new TransferJournal.Reservation(null, false));
        when(client.post(7L, request)).thenReturn("TX-TEST");
        return request;
    }
}
