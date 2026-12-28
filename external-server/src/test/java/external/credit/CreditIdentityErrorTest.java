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

    // 대출 신청과 심사가 거절돼도 영어가 아니라 이유에 맞는 한국어 안내가 나온다
    @Test void applicationRefusalsAreExplainedInKorean() {
        var platform = new CreditPlatformSnapshotController(null, null, null);
        var restricted = platform.failure(new CreditIdentityClient.Failure(422, "PLATFORM_RESTRICTED"));
        assertEquals(422, restricted.getStatusCode().value());
        assertEquals("PLATFORM_RESTRICTED", restricted.getBody().get("code"));
        assertTrue(restricted.getBody().get("message").contains("이상거래 확인"));
        assertTrue(platform.failure(new CreditIdentityClient.Failure(409, "ACTIVE_CONTRACT_EXISTS")).getBody().get("message").contains("이미 이용 중인"));
        assertTrue(platform.failure(new CreditIdentityClient.Failure(404, "ACCOUNT_NOT_FOUND")).getBody().get("message").contains("계좌를 찾을 수 없습니다"));
        assertTrue(platform.failure(new CreditIdentityClient.Failure(503, "CREDIT_PLATFORM_UNAVAILABLE")).getBody().get("message").contains("잠시 뒤"));
    }

    // 이용 제한으로 거절되면 서버1 이 확인한 사실만 구분해서 안내한다
    @Test void restrictionsAreExplainedByConfirmedFactsOnly() {
        var clear = new CreditPlatformSnapshotService.Account(1, "ACTIVE", "CLEAR", "BANK_LIFECYCLE");
        var frozen = new CreditPlatformSnapshotService.Account(2, "ACTIVE", "RESTRICTED", "BANK_LIFECYCLE");
        String incident = CreditFailureMessages.restriction(snapshot("RESTRICTED", "RESTRICTED", clear), true);
        assertTrue(incident.contains("이상거래") && !incident.contains("동결") && !incident.contains("이체 요청"));
        String pending = CreditFailureMessages.restriction(snapshot("RESTRICTED", "CLEAR", clear), true);
        assertTrue(pending.contains("결과가 확정되지 않은") && !pending.contains("이상거래"));
        assertTrue(CreditFailureMessages.restriction(snapshot("RESTRICTED", "RESTRICTED", frozen), true).contains("동결된 계좌"));
        assertTrue(CreditFailureMessages.restriction(snapshot("RESTRICTED", "RESTRICTED", clear), false).startsWith("신청 고객에게"));
        // 확인한 제한이 없으면 추측하지 않고 기본 안내를 쓴다
        assertNull(CreditFailureMessages.restriction(snapshot("CLEAR", "CLEAR", clear), true));
        assertNull(CreditFailureMessages.restriction(null, true));
        var detailed = controller.failure(new CreditIdentityClient.Failure(422, "PLATFORM_RESTRICTED", pending));
        assertEquals(422, detailed.getStatusCode().value());
        assertEquals("PLATFORM_RESTRICTED", detailed.getBody().get("code"));
        assertEquals(pending, detailed.getBody().get("message"));
    }

    private static CreditPlatformSnapshotService.Snapshot snapshot(String fds, String explanation, CreditPlatformSnapshotService.Account account) {
        return new CreditPlatformSnapshotService.Snapshot(7, true, "FINK_LIVE", java.time.Instant.now(), fds, explanation, java.util.List.of(account));
    }

    // 원인을 확정하지 못한 오류에만 추적번호가 붙고 , 추적번호는 응답 머리글의 요청 번호와 같다
    @Test void unknownFailuresCarryTheTraceNumber() {
        String trace = "0a1b2c3d-0000-4000-8000-000000000001";
        org.slf4j.MDC.put("requestId", trace);
        try {
            var unknown = controller.failure(new CreditIdentityClient.Failure(503, "CREDIT_UPSTREAM_REJECTED"));
            assertTrue(unknown.getBody().get("message").endsWith("(추적번호 0a1b2c3d)"));
            assertEquals(trace, unknown.getBody().get("traceId"));
            var known = controller.failure(new CreditIdentityClient.Failure(422, "EXCEEDS_DEBT"));
            assertFalse(known.getBody().get("message").contains("추적번호"));
            assertEquals(trace, external.common.log.RequestInfo.traceForCall());
        } finally {
            org.slf4j.MDC.remove("requestId");
        }
        assertFalse(external.common.log.RequestInfo.isTrace("0a1b2c3d\nFAKE LOG"));
        assertTrue(external.common.log.RequestInfo.isTrace(external.common.log.RequestInfo.traceForCall()));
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
        // 권한 없음 , 없는 자료 , 통신 장애는 정해 둔 코드만 구분한다
        assertEquals("FORBIDDEN", client.refusalCode(403, body("{\"code\":\"FORBIDDEN\"}")));
        assertEquals("CONTRACT_NOT_FOUND", client.refusalCode(404, body("{\"code\":\"CONTRACT_NOT_FOUND\"}")));
        assertEquals("PLATFORM_STATE_UNKNOWN", client.refusalCode(503, body("{\"code\":\"PLATFORM_STATE_UNKNOWN\"}")));
        assertEquals("CREDIT_UPSTREAM_REJECTED", client.refusalCode(422, body("{\"code\":\"PLATFORM_STATE_UNKNOWN\"}")));
    }

    private static byte[] body(String text) { return text.getBytes(java.nio.charset.StandardCharsets.UTF_8); }
}
