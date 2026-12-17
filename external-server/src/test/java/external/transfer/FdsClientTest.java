package external.transfer;

import external.ai.AiJobs;
import external.common.exception.BusinessException;
import external.transfer.dto.TransferCreateRequest;
import external.transfer.fds.FdsPredictionRequest;
import external.transfer.fds.FdsTransactions;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class FdsClientTest {
    private final AiJobs jobs = mock(AiJobs.class);
    private final FdsTransactions transactions = mock(FdsTransactions.class);
    private final FdsClient client = new FdsClient(jobs, JsonMapper.builder().build(), transactions);

    @BeforeEach
    void setup() {
        var current = new FdsPredictionRequest.Transaction(
                1, 7, "이체", 10, "recipient-1", "2026-12-16T10:00", null, "처리중");
        when(transactions.load("test-request", 7L))
                .thenReturn(new FdsPredictionRequest("test-request", current, List.of()));
    }

    private TransferCreateRequest request() {
        TransferCreateRequest request = new TransferCreateRequest();
        request.setRequestNo("test-request");
        request.setAmount(BigDecimal.TEN);
        request.setAccountId(7L);
        return request;
    }

    @Test
    void newlyEnqueuedRequestReturnsPendingImmediately() {
        when(jobs.enabled()).thenReturn(true);
        when(jobs.submit(eq("fds"), anyString(), any())).thenReturn(1L);
        check(TransferErrorCode.FDS_PENDING);
        verify(jobs, times(1)).read(eq("fds"), anyString());
    }

    @Test
    void completedPredictionDoesNotAuthorizeATransfer() {
        when(jobs.enabled()).thenReturn(true);
        when(jobs.read(eq("fds"), anyString())).thenReturn(Map.of(
                "status", "SUCCEEDED", "result",
                "{\"requestNo\":\"test-request\",\"status\":\"evaluated\",\"riskScore\":0.1,\"isSuspicious\":false}"));
        check(TransferErrorCode.FDS_PENDING);
    }

    @Test
    void failedOrMismatchedPredictionFailsClosed() {
        when(jobs.enabled()).thenReturn(true);
        when(jobs.read(eq("fds"), anyString())).thenReturn(
                Map.of("status", "FAILED"),
                Map.of("status", "SUCCEEDED", "result",
                        "{\"requestNo\":\"different\",\"status\":\"evaluated\",\"riskScore\":0.1,\"isSuspicious\":false}"));
        check(TransferErrorCode.FDS_UNAVAILABLE);
        check(TransferErrorCode.FDS_UNAVAILABLE);
    }

    @Test
    void numericResponseRequestNumberIsRejectedEvenWhenItMatchesAsText() {
        var request = request();
        request.setRequestNo("123");
        when(jobs.enabled()).thenReturn(true);
        when(jobs.read(eq("fds"), anyString())).thenReturn(Map.of("status", "SUCCEEDED", "result", """
                {"requestNo":123,"status":"evaluated","riskScore":0.1,"isSuspicious":false}
                """));
        var error = assertThrows(BusinessException.class, () -> client.requireApproval(request));
        assertEquals(TransferErrorCode.FDS_UNAVAILABLE, error.getErrorCode());
    }

    private void check(TransferErrorCode expected) {
        BusinessException error = assertThrows(BusinessException.class, () -> client.requireApproval(request()));
        assertEquals(expected, error.getErrorCode());
    }

    @Test
    void accountPasswordNeverEntersFdsJobPayloadOrDtoSerialization() {
        TransferCreateRequest request = request();
        request.setAccountPassword("4937");
        when(jobs.enabled()).thenReturn(true);
        when(jobs.submit(eq("fds"), anyString(), any())).thenReturn(1L);
        assertThrows(BusinessException.class, () -> client.requireApproval(request));
        var payload = org.mockito.ArgumentCaptor.forClass(Object.class);
        verify(jobs).submit(eq("fds"), anyString(), payload.capture());
        var json = JsonMapper.builder().build();
        var fields = json.readTree(json.writeValueAsString(payload.getValue()));
        assertEquals(3, fields.size());
        assertEquals("test-request", fields.get("requestNo").asString());
        assertEquals(10L, fields.path("current").path("amount").asLong());
        assertEquals("recipient-1", fields.path("current").path("to_account_no").asString());
        assertTrue(fields.path("current").get("processed_at").isNull());
        assertEquals(1L, fields.path("current").path("request_id").asLong());
        assertEquals(7L, fields.path("current").path("account_id").asLong());
        assertEquals(8, fields.path("current").size());
        assertTrue(fields.path("history").isArray());
        assertFalse(json.writeValueAsString(payload.getValue()).contains("4937"));
        assertFalse(json.writeValueAsString(request).contains("4937"));
        assertFalse(json.writeValueAsString(request).contains("accountPassword"));
    }
}
