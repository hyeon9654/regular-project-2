package external.sms;

import external.common.exception.BusinessException;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SmsSenderTest {
    @Test void disabledLocalSenderRejectsEveryPurposeWithoutProviderCredentials() {
        var sender = new SmsSender("", "", "", false);
        assertThrows(BusinessException.class, () -> sender.send("", ""));
        assertThrows(BusinessException.class, () -> sender.sendDeviceEnrollment("", ""));
        assertThrows(BusinessException.class, () -> sender.sendCreditAgreement("", ""));
    }
}
