package external.auth;

import external.common.exception.BusinessException;
import external.queue.LedgerQueue;
import external.queue.QueueTypes;
import external.sms.SmsSender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class DeviceEnrollmentServiceTest {
    private static final String PHONE = "01000000000";
    private static final String SOURCE = "test";
    private static final String ID = "challenge";
    private static final String DEVICE = "new";
    private static final String OLD_DEVICE = "old";
    private static final String CODE = "123456";
    private static final String PIN = "654321";
    private static final Long MEMBER = 7L;
    private final DeviceEnrollmentStore store = mock(DeviceEnrollmentStore.class);
    private final LedgerQueue ledger = mock(LedgerQueue.class);
    private final DeviceRepository devices = mock(DeviceRepository.class);
    private final CredentialRepository credentials = mock(CredentialRepository.class);
    private final PasswordEncoder passwords = mock(PasswordEncoder.class);
    private final PinCheckService pins = mock(PinCheckService.class);
    private final SmsSender sms = mock(SmsSender.class);
    private final DeviceEnrollmentService service =
            new DeviceEnrollmentService(store, ledger, devices, credentials, passwords, pins, sms);

    @AfterEach
    void stopSender() {
        service.stopSender();
    }

    @Test
    void verifiedOtpAndPinReplaceOnlyTheBoundDeviceOnce() {
        allowOtp();
        allowMember();
        when(store.claim(PHONE, ID, DEVICE)).thenReturn(challenge(), (DeviceEnrollmentStore.Challenge) null);
        when(devices.replaceDeviceUuid(MEMBER, OLD_DEVICE, DEVICE)).thenReturn(1);
        complete();
        assertFailure(AuthErrorCode.DEVICE_ENROLLMENT_INVALID);
        var order = inOrder(store, pins, devices);
        order.verify(store).consume(PHONE, ID);
        order.verify(pins).checkPin(MEMBER, PIN);
        order.verify(devices).replaceDeviceUuid(MEMBER, OLD_DEVICE, DEVICE);
        verifyNoInteractions(credentials, sms);
    }

    @Test
    void incorrectOtpDoesNotConsumeCodeOrCheckPin() {
        allowOtp();
        when(passwords.matches(CODE, "hash")).thenReturn(false);
        assertFailure(AuthErrorCode.DEVICE_ENROLLMENT_INVALID);
        verify(store).release(PHONE, ID);
        verify(store, never()).consume(PHONE, ID);
        verifyNoInteractions(ledger, pins, devices, sms);
    }

    @Test
    void lostClaimCannotReachPinOrDeviceUpdate() {
        allowOtp();
        when(store.consume(PHONE, ID)).thenReturn(false);
        assertFailure(AuthErrorCode.DEVICE_ENROLLMENT_INVALID);
        verifyNoInteractions(ledger, pins, devices);
    }

    @Test
    void changedPhoneOwnerCannotReachPinOrUpdate() {
        allowOtp();
        when(ledger.ask(QueueTypes.FIND_DEVICE_ENROLLMENT_MEMBER, null, Map.of("phone", PHONE),
                DeviceEnrollmentService.MemberMatch.class)).thenReturn(new DeviceEnrollmentService.MemberMatch(8L));
        assertFailure(AuthErrorCode.DEVICE_ENROLLMENT_RESTART);
        verifyNoInteractions(pins, devices);
    }

    @Test
    void incorrectPinNeverUpdatesTheDevice() {
        allowOtp();
        allowMember();
        doThrow(new BusinessException(AuthErrorCode.PIN_MISMATCH)).when(pins).checkPin(MEMBER, PIN);
        assertFailure(AuthErrorCode.PIN_MISMATCH);
        verifyNoInteractions(devices);
    }

    private void allowOtp() {
        when(store.allow("verify-source", SOURCE, 60, 60)).thenReturn(true);
        when(store.allow("verify-global", "all", 120, 60)).thenReturn(true);
        when(store.claim(PHONE, ID, DEVICE)).thenReturn(challenge());
        when(store.consume(PHONE, ID)).thenReturn(true);
        when(passwords.matches(CODE, "hash")).thenReturn(true);
    }

    private void allowMember() {
        when(ledger.ask(QueueTypes.FIND_DEVICE_ENROLLMENT_MEMBER, null, Map.of("phone", PHONE),
                DeviceEnrollmentService.MemberMatch.class)).thenReturn(new DeviceEnrollmentService.MemberMatch(MEMBER));
        when(store.allow("pin-member", MEMBER.toString(), 5, 600)).thenReturn(true);
    }

    private DeviceEnrollmentStore.Challenge challenge() {
        return new DeviceEnrollmentStore.Challenge(MEMBER, OLD_DEVICE, "hash");
    }

    private void complete() {
        service.complete(PHONE, DEVICE, ID, CODE, PIN, SOURCE);
    }

    private void assertFailure(AuthErrorCode code) {
        assertEquals(code, assertThrows(BusinessException.class, this::complete).getErrorCode());
    }
}
