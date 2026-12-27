package credit.integration;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FinkAgreementTermsTest {
    private static final String ORIGINAL = "Educational Fink overdraft agreement. Conditions are bound to the approved application version. The one-year term begins on genuine activation. SMS is additional possession verification, not bank certificate signing or income verification. Funds and activation remain blocked until approved platform dependencies are ready.";

    @Test void translatesExistingAgreementWithoutChangingItsVersion() {
        String body = FinkAgreementService.agreementBody("FINK-EDU-CREDIT-2026-01", ORIGINAL);
        assertTrue(body.contains("계약 기간 1년"));
        assertTrue(body.contains("소득 확인을 대신하지 않습니다"));
        assertTrue(body.contains("자금 실행은 제한됩니다"));
        assertFalse(body.contains("Educational"));
    }

    @Test void preservesOtherVersionsAndChangedTerms() {
        assertEquals(ORIGINAL, FinkAgreementService.agreementBody("OTHER", ORIGINAL));
        assertEquals("변경 약관", FinkAgreementService.agreementBody("FINK-EDU-CREDIT-2026-01", "변경 약관"));
    }

    @Test void exposesTheChallengeIdentifierUsedByTheCustomerScreen() {
        var id = java.util.UUID.randomUUID();
        var expiry = java.time.Instant.parse("2026-12-27T12:30:00Z");
        var response = FinkAgreementService.challengeResponse(java.util.Map.of("challenge_id", id, "expires_at", expiry));
        assertEquals(id, response.get("challengeId"));
        assertEquals(expiry, response.get("expiresAt"));
        assertEquals(id, response.get("challenge_id"));
        assertFalse(response.containsKey("code"));
    }
}
