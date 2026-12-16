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
        check(TransferErrorCode.FDS_UNAVAILABLE);
    }

    @Test
    void checksRealPredictionContractBeforeAuthorizingTheRequest() {
        when(jobs.enabled()).thenReturn(true);
        when(jobs.read(eq("fds"), anyString())).thenReturn(
                evaluated(0.4, false), evaluated(0.7, true), evaluated(0.7, false));
        assertDoesNotThrow(() -> client.requireApproval(request()));
        var detection = assertThrows(FdsClient.Detection.class, () -> client.requireApproval(request()));
        assertEquals("demo-v2-tuned_6", detection.version());
        check(TransferErrorCode.FDS_UNAVAILABLE);
    }

    private Map<String, String> evaluated(double score, boolean anomaly) {
        return Map.of("status", "SUCCEEDED", "result", """
                {"requestNo":"test-request","status":"evaluated","modelName":"lightgbm",
                "modelVersion":"demo-v2-tuned_6","threshold":0.7,"riskScore":%s,"isAnomaly":%s}
                """.formatted(score, anomaly));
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
}
