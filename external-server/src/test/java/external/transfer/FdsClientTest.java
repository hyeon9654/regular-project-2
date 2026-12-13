package external.transfer;

import external.ai.AiJobs;
import external.common.exception.BusinessException;
import external.transfer.dto.TransferCreateRequest;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class FdsClientTest {
    private final AiJobs jobs = mock(AiJobs.class);
    private final FdsClient client = new FdsClient(jobs, JsonMapper.builder().build());

    private TransferCreateRequest request() {
        TransferCreateRequest request = new TransferCreateRequest();
        request.setRequestNo("test-request");
        request.setAmount(BigDecimal.TEN);
        return request;
    }

    @Test
    void newlyEnqueuedRequestReturnsPendingImmediately() {
        when(jobs.enabled()).thenReturn(true);
        when(jobs.submit(eq("fds"), anyString(), any())).thenReturn(1L);
        check(TransferErrorCode.FDS_PENDING);
        verify(jobs, never()).read(anyString(), anyString());
    }

    @Test
    void completedPredictionDoesNotAuthorizeAnUnevaluatedTransfer() {
        when(jobs.enabled()).thenReturn(true);
        when(jobs.read(eq("fds"), anyString())).thenReturn(Map.of(
                "status", "SUCCEEDED", "result",
                "{\"requestNo\":\"test-request\",\"status\":\"not_evaluated\",\"riskScore\":null}"));
        check(TransferErrorCode.FDS_PENDING);
    }

    @Test
    void failedOrMismatchedPredictionFailsClosed() {
        when(jobs.enabled()).thenReturn(true);
        when(jobs.read(eq("fds"), anyString())).thenReturn(
                Map.of("status", "FAILED"),
                Map.of("status", "SUCCEEDED", "result",
                        "{\"requestNo\":\"different\",\"status\":\"not_evaluated\",\"riskScore\":null}"));
        check(TransferErrorCode.FDS_UNAVAILABLE);
        check(TransferErrorCode.FDS_UNAVAILABLE);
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
        assertEquals(2, fields.size());
        assertEquals("test-request", fields.get("requestNo").asString());
        assertEquals("10", fields.get("amount").asString());
        assertFalse(json.writeValueAsString(request).contains("4937"));
        assertFalse(json.writeValueAsString(request).contains("accountPassword"));
    }
}
