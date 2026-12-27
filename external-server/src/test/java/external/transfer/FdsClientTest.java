package external.transfer;

import external.ai.AiJobs;
import external.common.exception.BusinessException;
import external.incident.IncidentService;
import external.transfer.dto.TransferCreateRequest;
import external.transfer.fds.FdsPredictionRequest;
import external.transfer.fds.FdsTransactions;
import external.transfer.fds.ShadowJobs;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class FdsClientTest {
    private final AiJobs jobs = mock(AiJobs.class);
    private final FdsTransactions transactions = mock(FdsTransactions.class);
    private final IncidentService incidents = mock(IncidentService.class);
    private final ShadowJobs shadow = mock(ShadowJobs.class);
    private final FdsClient client = new FdsClient(jobs, JsonMapper.builder().build(), transactions,
            Optional.of(incidents), Optional.of(shadow));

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
    void shadowCheckIsOfferedOnceAfterTheFdsJobIsRegistered() {
        when(jobs.enabled()).thenReturn(true);
        when(jobs.submit(eq("fds"), anyString(), any())).thenReturn(1L);
        check(TransferErrorCode.FDS_PENDING);
        var id = org.mockito.ArgumentCaptor.forClass(String.class);
        var order = inOrder(jobs, shadow);
        order.verify(jobs).submit(eq("fds"), id.capture(), any());
        order.verify(shadow).offer(id.getValue(), "test-request", 7L);
        when(jobs.read(eq("fds"), anyString())).thenReturn(Map.of("status", "RUNNING"));
        check(TransferErrorCode.FDS_PENDING);
        verifyNoMoreInteractions(shadow);
    }

    @Test
    void shadowCheckIsNotOfferedWithoutANewFdsJob() {
        when(jobs.enabled()).thenReturn(true);
        when(jobs.submit(eq("fds"), anyString(), any())).thenReturn(-1L);
        check(TransferErrorCode.FDS_UNAVAILABLE);
        when(jobs.submit(eq("fds"), anyString(), any())).thenThrow(new IllegalStateException("fixture"));
        check(TransferErrorCode.FDS_UNAVAILABLE);
        verifyNoInteractions(shadow);
    }

    @Test
    void outcomeIsTheSameWithoutTheShadowBean() {
        var plain = new FdsClient(jobs, JsonMapper.builder().build(), transactions, Optional.of(incidents), Optional.empty());
        when(jobs.enabled()).thenReturn(true);
        when(jobs.submit(eq("fds"), anyString(), any())).thenReturn(1L);
        var error = assertThrows(BusinessException.class, () -> plain.requireApproval(7L, request()));
        assertEquals(TransferErrorCode.FDS_PENDING, error.getErrorCode());
    }

    @Test
    void completedPredictionDoesNotAuthorizeATransfer() {
        when(jobs.enabled()).thenReturn(true);
        when(jobs.read(eq("fds"), anyString())).thenReturn(prediction("NORMAL", 0.1, false));
        check(TransferErrorCode.FDS_PENDING);
        verifyNoInteractions(incidents);
    }

    @Test
    void demoAllowsNormalPrediction() {
        enableDemoPolicy();
        when(jobs.read(eq("fds"), anyString())).thenReturn(prediction("NORMAL", 0.1, false));
        assertDoesNotThrow(() -> client.requireApproval(7L, request()));
        verify(incidents, never()).registerModelDetection(anyString(), anyLong(), anyBoolean());
    }

    @Test
    void approvalJobIsBoundToTheOriginalAndValidityWindow() {
        var request = request();
        request.setToAccountNo("110-123");
        var original = FdsClient.jobId(7L, request, 1);
        assertNotEquals(original, FdsClient.jobId(8L, request, 1));
        assertNotEquals(original, FdsClient.jobId(7L, request, 2));
        request.setAmount(BigDecimal.ONE);
        assertNotEquals(original, FdsClient.jobId(7L, request, 1));
        request.setAmount(BigDecimal.TEN);
        request.setToAccountNo("110-456");
        assertNotEquals(original, FdsClient.jobId(7L, request, 1));
        request.setToAccountNo("110-123");
        request.setAccountId(8L);
        assertNotEquals(original, FdsClient.jobId(7L, request, 1));
        request.setAccountId(7L);
        request.setRequestNo("different");
        assertNotEquals(original, FdsClient.jobId(7L, request, 1));
    }

    @Test
    void demoRegistersLowAndHighPredictionsAndHoldsBoth() {
        enableDemoPolicy();
        when(jobs.read(eq("fds"), anyString())).thenReturn(
                prediction("LOW", 0.75, true), prediction("HIGH", 0.80, true));
        check(TransferErrorCode.FDS_HELD);
        check(TransferErrorCode.FDS_HELD);
        verify(incidents).registerModelDetection("test-request", 7L, false);
        verify(incidents).registerModelDetection("test-request", 7L, true);
    }

    @Test
    void demoKeepsExistingIncidentOnHoldWithoutReadingAnExpiredResult() {
        enableDemoPolicy();
        when(jobs.enabled()).thenReturn(false);
        when(incidents.hasDetection("test-request", 7L)).thenReturn(true);
        check(TransferErrorCode.FDS_HELD);
        verify(jobs, never()).read(anyString(), anyString());
    }

    @Test
    void releasedIncidentAllowsRecheckButStillRequiresNormalResult() {
        enableDemoPolicy();
        when(incidents.hasDetection("test-request", 7L)).thenReturn(true);
        when(incidents.isDetectionReleased("test-request", 7L)).thenReturn(true);
        when(jobs.read(eq("fds"), anyString())).thenReturn(Map.of("status", "RUNNING"),
                prediction("NORMAL", 0.1, false));
        check(TransferErrorCode.FDS_PENDING);
        assertDoesNotThrow(() -> client.requireApproval(7L, request()));
    }

    @Test
    void demoRejectsInconsistentRiskContract() {
        enableDemoPolicy();
        when(jobs.read(eq("fds"), anyString())).thenReturn(prediction("NORMAL", 0.85, true));
        check(TransferErrorCode.FDS_UNAVAILABLE);
        verify(incidents, never()).registerModelDetection(anyString(), anyLong(), anyBoolean());
    }

    private void enableDemoPolicy() {
        ReflectionTestUtils.setField(client, "demoPolicyEnabled", true);
        when(jobs.enabled()).thenReturn(true);
    }

    private Map<String, String> prediction(String level, double score, boolean suspicious) {
        return Map.of("status", "SUCCEEDED", "result", """
                {"requestNo":"test-request","status":"evaluated","riskScore":%s,"isSuspicious":%s,"riskLevel":"%s"}
                """.formatted(score, suspicious, level));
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
        var error = assertThrows(BusinessException.class, () -> client.requireApproval(7L, request));
        assertEquals(TransferErrorCode.FDS_UNAVAILABLE, error.getErrorCode());
    }

    private void check(TransferErrorCode expected) {
        BusinessException error = assertThrows(BusinessException.class, () -> client.requireApproval(7L, request()));
        assertEquals(expected, error.getErrorCode());
    }

    @Test
    void accountPasswordNeverEntersFdsJobPayloadOrDtoSerialization() {
        TransferCreateRequest request = request();
        request.setAccountPassword("4937");
        when(jobs.enabled()).thenReturn(true);
        when(jobs.submit(eq("fds"), anyString(), any())).thenReturn(1L);
        assertThrows(BusinessException.class, () -> client.requireApproval(7L, request));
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
