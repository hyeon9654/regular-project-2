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

    @Override
    public void requireApproval(TransferCreateRequest request) {
        TransferErrorCode outcome = TransferErrorCode.FDS_UNAVAILABLE;
        try {
            if (jobs.enabled()) {
                outcome = check(request);
            }
        } catch (RuntimeException error) {
            throw new BusinessException(TransferErrorCode.FDS_UNAVAILABLE);
        }
        throw new BusinessException(outcome);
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
                    && result.path("requestNo").isString() && requestNo.equals(result.path("requestNo").asString())
                    && result.path("status").isString() && "not_evaluated".equals(result.path("status").asString())
                    && result.path("riskScore").isNull()) {
                return TransferErrorCode.FDS_PENDING;
            }
        }
        return TransferErrorCode.FDS_UNAVAILABLE;
    }
}
