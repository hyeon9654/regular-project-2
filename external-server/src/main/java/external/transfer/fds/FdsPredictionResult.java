package external.transfer.fds;

import tools.jackson.databind.JsonNode;

/** Evaluated worker result read from a succeeded FDS job. */
public record FdsPredictionResult(String requestNo, String status, double riskScore, boolean isSuspicious) {
    public static FdsPredictionResult fromJson(JsonNode result) {
        if (result == null || !result.isObject()
                || !result.path("requestNo").isString() || !result.path("status").isString()
                || !result.path("riskScore").isNumber() || !result.path("isSuspicious").isBoolean()) {
            throw new IllegalArgumentException("Invalid FDS result fields");
        }
        return new FdsPredictionResult(result.path("requestNo").asString(), result.path("status").asString(),
                result.path("riskScore").asDouble(), result.path("isSuspicious").asBoolean());
    }

    public FdsPredictionResult {
        if (requestNo == null || requestNo.isBlank() || requestNo.length() > 30 || !"evaluated".equals(status)
                || !Double.isFinite(riskScore) || riskScore < 0 || riskScore > 1) {
            throw new IllegalArgumentException("Invalid FDS result values");
        }
    }
}
