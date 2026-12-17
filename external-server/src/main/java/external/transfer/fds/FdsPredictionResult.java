package external.transfer.fds;

import tools.jackson.databind.JsonNode;

/** Evaluated worker result read from a succeeded FDS job. */
public record FdsPredictionResult(String requestNo, String status, double riskScore, boolean isSuspicious,
                                  RiskLevel riskLevel) {
    public enum RiskLevel { NORMAL, LOW, HIGH }

    public static FdsPredictionResult fromJson(JsonNode result) {
        if (result == null || !result.isObject()
                || !result.path("requestNo").isString() || !result.path("status").isString()
                || !result.path("riskScore").isNumber() || !result.path("isSuspicious").isBoolean()
                || !result.path("riskLevel").isString()) {
            throw new IllegalArgumentException("Invalid FDS result fields");
        }
        return new FdsPredictionResult(result.path("requestNo").asString(), result.path("status").asString(),
                result.path("riskScore").asDouble(), result.path("isSuspicious").asBoolean(),
                RiskLevel.valueOf(result.path("riskLevel").asString()));
    }

    public FdsPredictionResult {
        if (requestNo == null || requestNo.isBlank() || requestNo.length() > 30 || !"evaluated".equals(status)
                || !Double.isFinite(riskScore) || riskScore < 0 || riskScore > 1
                || riskLevel == null || isSuspicious != (riskLevel != RiskLevel.NORMAL)) {
            throw new IllegalArgumentException("Invalid FDS result values");
        }
    }
}
