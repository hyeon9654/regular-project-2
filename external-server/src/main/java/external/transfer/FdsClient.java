package external.transfer;

import external.ai.AiJobs;
import external.common.exception.BusinessException;
import external.transfer.dto.TransferCreateRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;

@Component
@RequiredArgsConstructor
class FdsClient implements TransferRiskCheck {
    private final AiJobs jobs;
    private final JsonMapper json;

    private record Prediction(String requestNo, String amount) {}

    static final class Detection extends BusinessException {
        private final String version;

        Detection(String version) {
            super(TransferErrorCode.FDS_DETECTED);
            this.version = version;
        }

        String version() {
            return version;
        }
    }

    @Override
    public void requireApproval(TransferCreateRequest request) {
        TransferErrorCode outcome = TransferErrorCode.FDS_UNAVAILABLE;
        try {
            if (jobs.enabled()) {
                outcome = check(request);
            }
        } catch (Detection detection) {
            throw detection;
        } catch (RuntimeException error) {
            throw new BusinessException(TransferErrorCode.FDS_UNAVAILABLE);
        }
        if (outcome != null) {
            throw new BusinessException(outcome);
        }
    }

    private TransferErrorCode check(TransferCreateRequest request) {
        String requestNo = request.getRequestNo();
        String id = UUID.nameUUIDFromBytes(requestNo.getBytes(StandardCharsets.UTF_8)).toString();
        Prediction payload = new Prediction(requestNo, request.getAmount().toBigIntegerExact().toString());
        long submitted = jobs.submit("fds", id, payload);
        if (submitted > 0) {
            return TransferErrorCode.FDS_PENDING;
        }
        if (submitted < 0) {
            return TransferErrorCode.FDS_UNAVAILABLE;
        }
        Map<String, String> job = jobs.read("fds", id);
        String status = job.get("status");
        if ("QUEUED".equals(status) || "RUNNING".equals(status)) {
            return TransferErrorCode.FDS_PENDING;
        }
        if ("SUCCEEDED".equals(status)) {
            JsonNode result = json.readTree(job.get("result"));
            if (result != null && result.isObject()
                    && result.path("requestNo").isString()
                    && requestNo.equals(result.path("requestNo").asText())
                    && "evaluated".equals(result.path("status").asText())
                    && result.path("isAnomaly").isBoolean()
                    && result.path("riskScore").isNumber()
                    && result.path("threshold").isNumber()
                    && result.path("modelName").isString() && !result.path("modelName").asText().isBlank()
                    && result.path("modelVersion").isString()) {
                double score = result.path("riskScore").asDouble();
                double threshold = result.path("threshold").asDouble();
                boolean anomaly = result.path("isAnomaly").asBoolean();
                String version = result.path("modelVersion").asText();
                if (score >= 0 && score <= 1 && threshold > 0 && threshold < 1
                        && anomaly == (score >= threshold) && version.matches("[A-Za-z0-9._-]{1,80}")) {
                    if (anomaly) {
                        throw new Detection(version);
                    }
                    return null;
                }
            }
        }
        return TransferErrorCode.FDS_UNAVAILABLE;
    }
}
