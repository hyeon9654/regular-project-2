package external.incident;

import external.incident.involvement.IncidentInvolvementRepository;
import external.incident.progress.IncidentProgressRepository;
import external.notification.NotificationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.mockito.Mockito.*;

class IncidentServiceTest {
    private final IncidentRepository incidents = mock(IncidentRepository.class);
    private final IncidentProgressRepository progress = mock(IncidentProgressRepository.class);
    private final IncidentInvolvementRepository involvement = mock(IncidentInvolvementRepository.class);
    private final NotificationService notifications = mock(NotificationService.class);
    private final IncidentService service = new IncidentService(incidents, progress, involvement, notifications);
    private final LocalDateTime detectedAt = LocalDateTime.of(2026, 12, 14, 15, 0);

    @BeforeEach
    void prepareNewIncident() {
        var transfer = mock(IncidentRepository.TransferOwnerRow.class);
        when(transfer.getRequestId()).thenReturn(10L);
        when(transfer.getMemberId()).thenReturn(3640L);
        when(incidents.lockTransferRequest("RQ-TEST")).thenReturn(Optional.of(transfer));
        when(incidents.findExistingCaseNo(10L)).thenReturn(Optional.empty());
        var registration = mock(IncidentRepository.CaseRegistration.class);
        when(registration.getCaseId()).thenReturn(20L);
        when(registration.getCreatedAt()).thenReturn(detectedAt);
        when(incidents.reserveCase()).thenReturn(registration);
        when(involvement.insertTransferResult(20L, 10L)).thenReturn(true);
    }

    @Test
    void highRiskImmediatelyRequestsExplanationAfterRecordingDetection() {
        service.registerMockDetection("RQ-TEST", "고위험");

        var events = inOrder(progress, notifications);
        events.verify(progress).insertDetection(20L, detectedAt);
        events.verify(notifications).saveNotification(3640L, "소명요청", "소명서류 요청");
        verifyNoMoreInteractions(progress);
        verifyNoMoreInteractions(notifications);
    }

    @Test
    void lowRiskStaysAtDetection() {
        service.registerMockDetection("RQ-TEST", "저위험");

        verify(incidents).insertMockIncident(eq(20L), anyString(), eq(10L), eq("저위험"), eq(detectedAt));
        verify(progress).insertDetection(20L, detectedAt);
        verifyNoMoreInteractions(progress);
        verify(notifications).saveNotification(3640L, "탐지", "출금거래 일시제한");
        verifyNoMoreInteractions(notifications);
    }

    @Test
    void modelHighRiskRequestsExplanationWithoutACompletedLedgerEntry() {
        prepareModelTransfer();
        service.registerModelDetection("RQ-TEST", 7L, true);

        verify(incidents).insertModelIncident(20L, "FD-0000000000000014", 10L, "고위험",
                detectedAt, detectedAt.plusHours(72));
        var events = inOrder(progress, notifications);
        events.verify(progress).insertDetection(20L, detectedAt);
        events.verify(notifications).saveNotification(3640L, "소명요청", "소명서류 요청 · FD-0000000000000014");
        verifyNoMoreInteractions(progress);
        verifyNoInteractions(involvement);
    }

    @Test
    void modelLowRiskAwaitsStaffReviewAndIgnoresDuplicateDetection() {
        prepareModelTransfer();
        when(incidents.findExistingCaseNo(10L)).thenReturn(Optional.empty(), Optional.of("FD-0000000000000014"));
        service.registerModelDetection("RQ-TEST", 7L, false);
        service.registerModelDetection("RQ-TEST", 7L, false);

        verify(incidents).insertModelIncident(20L, "FD-0000000000000014", 10L, "저위험", detectedAt, null);
        verify(progress).insertDetection(20L, detectedAt);
        verifyNoMoreInteractions(progress);
        verify(notifications).saveNotification(3640L, "탐지", "이상거래 탐지 · FD-0000000000000014");
        verifyNoMoreInteractions(notifications);
        verifyNoInteractions(involvement);
    }

    private void prepareModelTransfer() {
        var transfer = mock(IncidentRepository.TransferOwnerRow.class);
        when(transfer.getRequestId()).thenReturn(10L);
        when(transfer.getMemberId()).thenReturn(3640L);
        when(incidents.lockPendingTransfer("RQ-TEST", 7L)).thenReturn(Optional.of(transfer));
    }
}
