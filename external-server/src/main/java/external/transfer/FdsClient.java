package external.transfer;

import external.ai.AiJobs;
import external.common.exception.BusinessException;
import external.incident.IncidentService;
import external.transfer.dto.TransferCreateRequest;
import external.transfer.fds.FdsPredictionResult;
import external.transfer.fds.FdsTransactions;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Component
@RequiredArgsConstructor
class FdsClient implements TransferRiskCheck {
    private final AiJobs jobs;
    private final JsonMapper json;
    private final FdsTransactions transactions;
    private final Optional<IncidentService> incidents;

    @Value("${fink.fds.demo-policy.enabled:false}")
    private boolean demoPolicyEnabled;

    @Override
    public void requireApproval(TransferCreateRequest request) {
        TransferErrorCode outcome;
        try {
            IncidentService incidentService = demoPolicyEnabled ? incidents.orElseThrow() : null;
            if (incidentService != null && incidentService.hasDetection(request.getRequestNo(), request.getAccountId())) {
                outcome = incidentService.isDetectionReleased(request.getRequestNo(), request.getAccountId())
                        ? null : TransferErrorCode.FDS_HELD;
            } else {
                outcome = jobs.enabled() ? check(request, incidentService) : TransferErrorCode.FDS_UNAVAILABLE;
            }
        } catch (RuntimeException error) {
            outcome = TransferErrorCode.FDS_UNAVAILABLE;
        }
        if (outcome != null) throw new BusinessException(outcome);
    }

    private TransferErrorCode check(TransferCreateRequest request, IncidentService incidentService) {
        String requestNo = request.getRequestNo();
        long accountId = request.getAccountId();

        // Use a separate key for results that include a risk level.
        String id = UUID.nameUUIDFromBytes(("transaction-history:risk-level:" + requestNo)
                .getBytes(StandardCharsets.UTF_8)).toString();
        Map<String, String> job = jobs.read("fds", id);
        if (job.isEmpty()) {
            long submitted = jobs.submit("fds", id, transactions.load(requestNo, accountId));
            if (submitted > 0) return TransferErrorCode.FDS_PENDING;
            if (submitted < 0) return TransferErrorCode.FDS_UNAVAILABLE;
            job = jobs.read("fds", id);
        }

        String status = job.get("status");
        if ("QUEUED".equals(status) || "RUNNING".equals(status)) {
            return TransferErrorCode.FDS_PENDING;
        }
        if ("SUCCEEDED".equals(status) && job.get("result") != null) {
            FdsPredictionResult result = FdsPredictionResult.fromJson(json.readTree(job.get("result")));
            if (requestNo.equals(result.requestNo())) {
                if (incidentService == null) return TransferErrorCode.FDS_PENDING;
                if (result.riskLevel() == FdsPredictionResult.RiskLevel.NORMAL) return null;
                incidentService.registerModelDetection(requestNo, accountId,
                        result.riskLevel() == FdsPredictionResult.RiskLevel.HIGH);
                return TransferErrorCode.FDS_HELD;
            }
        }
        return TransferErrorCode.FDS_UNAVAILABLE;
    }
}
