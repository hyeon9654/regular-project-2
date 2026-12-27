package external.credit;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CreditIdentityErrorTest {
    private final CreditIdentityController controller = new CreditIdentityController(null, null);

    @Test void passwordMismatchIsExplainedInKorean() {
        var response = controller.failure(new CreditIdentityClient.Failure(403, "ACCOUNT_PASSWORD_MISMATCH"));
        assertEquals(403, response.getStatusCode().value());
        assertEquals("ACCOUNT_PASSWORD_MISMATCH", response.getBody().get("code"));
        assertTrue(response.getBody().get("message").contains("일치하지 않습니다"));
    }

    @Test void lockedPasswordHasADistinctMessage() {
        var response = controller.failure(new CreditIdentityClient.Failure(423, "ACCOUNT_PASSWORD_LOCKED"));
        assertEquals(423, response.getStatusCode().value());
        assertTrue(response.getBody().get("message").contains("잠겨 있습니다"));
    }

    @Test void genericFundingFailureDoesNotMentionSms() {
        var response = controller.failure(new CreditIdentityClient.Failure(503, "CREDIT_BANK_UNCONFIRMED"));
        assertTrue(response.getBody().get("message").contains("은행"));
        assertFalse(response.getBody().get("message").contains("문자"));
    }
}
