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

    // 인출 , 상환 , 연장 , 종료가 거절되면 이유마다 다른 한국어 안내가 나온다
    @Test void fundingRefusalsAreExplainedInKorean() {
        var funding = new CreditFundingController(null);
        var closure = funding.failure(new CreditIdentityClient.Failure(422, "CLOSURE_OBLIGATIONS"));
        assertEquals(422, closure.getStatusCode().value());
        assertEquals("CLOSURE_OBLIGATIONS", closure.getBody().get("code"));
        assertTrue(closure.getBody().get("message").contains("종료할 수 없습니다"));
        assertTrue(funding.failure(new CreditIdentityClient.Failure(422, "FUNDING_CAPACITY_EXCEEDED")).getBody().get("message").contains("한도를 넘었습니다"));
        assertTrue(funding.failure(new CreditIdentityClient.Failure(422, "OTP_EXPIRED")).getBody().get("message").contains("유효시간"));
        // 모르는 이유도 영어가 아니라 한국어 기본 안내가 나온다
        assertTrue(funding.failure(new CreditIdentityClient.Failure(503, "CREDIT_UPSTREAM_REJECTED")).getBody().get("message").contains("처리하지 못했습니다"));
    }

    // 미리 정한 이유만 전달하고 , SQL 이나 외부 서비스 원문은 전달하지 않는다
    @Test void onlyAllowedUpstreamReasonsAreRelayed() {
        var client = new CreditIdentityClient(null, null, tools.jackson.databind.json.JsonMapper.builder().build());
        assertEquals("FUNDING_CAPACITY_EXCEEDED", client.refusalCode(422, body("{\"code\":\"FUNDING_CAPACITY_EXCEEDED\",\"message\":\"raw\"}")));
        assertEquals("PAYMENT_PENDING", client.refusalCode(409, body("{\"code\":\"PAYMENT_PENDING\"}")));
        assertEquals("OTP_DELIVERY_UNCONFIRMED", client.refusalCode(503, body("{\"code\":\"OTP_DELIVERY_UNCONFIRMED\"}")));
        for (String hidden : new String[] { "{\"code\":\"ERROR: relation credit.x does not exist\"}", "{\"code\":\"INTERNAL_ERROR\"}", "{\"code\":null}", "[]", "<html>", "" }) {
            assertEquals("CREDIT_UPSTREAM_REJECTED", client.refusalCode(422, body(hidden)));
        }
        // 결과가 확정되지 않은 503 과 로그인·권한 오류는 확정 거절처럼 보이면 안 된다
        assertEquals("CREDIT_UPSTREAM_REJECTED", client.refusalCode(503, body("{\"code\":\"FUNDING_CAPACITY_EXCEEDED\"}")));
        assertEquals("CREDIT_UPSTREAM_REJECTED", client.refusalCode(401, body("{\"code\":\"UNAUTHORIZED\"}")));
        assertEquals("CREDIT_UPSTREAM_REJECTED", client.refusalCode(403, body("{\"code\":\"PLATFORM_RESTRICTED\"}")));
    }

    private static byte[] body(String text) { return text.getBytes(java.nio.charset.StandardCharsets.UTF_8); }
}
