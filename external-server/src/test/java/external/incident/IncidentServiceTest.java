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
        var registration = mock(IncidentRepository.MockCaseRegistration.class);
        when(registration.getCaseId()).thenReturn(20L);
        when(registration.getCreatedAt()).thenReturn(detectedAt);
        when(incidents.reserveMockCase()).thenReturn(registration);
        when(involvement.insertTransferResult(20L, 10L)).thenReturn(true);
    }

    @Test
    void highRiskImmediatelyRequestsExplanationAfterRecordingDetection() {
        service.registerMockDetection("RQ-TEST", "고위험");

        var events = inOrder(progress, notifications);
        events.verify(progress).insertDetection(20L, detectedAt);
        events.verify(progress).insertAutomaticExplanationRequest(20L, detectedAt);
        events.verify(notifications).saveNotification(3640L, "소명요청", "소명서류 요청");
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
}
