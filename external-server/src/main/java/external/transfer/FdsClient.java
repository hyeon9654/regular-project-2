package external.transfer;

import external.ai.AiJobs;
import external.common.exception.BusinessException;
import external.incident.IncidentService;
import external.transfer.dto.TransferCreateRequest;
import external.transfer.fds.FdsPredictionResult;
import external.transfer.fds.FdsTransactions;
import external.transfer.fds.ShadowJobs;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Component
@RequiredArgsConstructor
class FdsClient implements TransferRiskCheck {
    private static final long APPROVAL_SECONDS = 300;
    private final AiJobs jobs;
    private final JsonMapper json;
    private final FdsTransactions transactions;
    private final Optional<IncidentService> incidents;
    private final Optional<ShadowJobs> shadow;

    @Value("${fink.fds.demo-policy.enabled:false}")
    private boolean demoPolicyEnabled;

    @Override
    public Instant requireApproval(Long member, TransferCreateRequest request) {
        Instant now = Instant.now();
        long window = now.getEpochSecond() / APPROVAL_SECONDS;
        Instant expiresAt = Instant.ofEpochSecond((window + 1) * APPROVAL_SECONDS);
        TransferErrorCode outcome;
        try {
            IncidentService incidentService = demoPolicyEnabled ? incidents.orElseThrow() : null;
            if (incidentService != null && incidentService.hasDetection(request.getRequestNo(), request.getAccountId())
                    && !incidentService.isDetectionReleased(request.getRequestNo(), request.getAccountId())) {
                outcome = TransferErrorCode.FDS_HELD;
            } else {
                outcome = jobs.enabled() ? check(member, request, incidentService, window) : TransferErrorCode.FDS_UNAVAILABLE;
            }
        } catch (RuntimeException error) {
            outcome = TransferErrorCode.FDS_UNAVAILABLE;
        }
        if (outcome != null) throw new BusinessException(outcome);
        if (!Instant.now().isBefore(expiresAt)) throw new BusinessException(TransferErrorCode.FDS_PENDING);
        return expiresAt;
    }

    static String jobId(Long member, TransferCreateRequest request, long window) {
        String binding = "transfer-preflight:" + window + ":" + member + ":" + request.getAccountId()
                + ":" + request.getToAccountNo() + ":" + request.getAmount().stripTrailingZeros().toPlainString()
                + ":" + request.getRequestNo();
        return UUID.nameUUIDFromBytes(binding.getBytes(StandardCharsets.UTF_8)).toString();
    }

    private TransferErrorCode check(Long member, TransferCreateRequest request, IncidentService incidentService, long window) {
        String requestNo = request.getRequestNo();
        long accountId = request.getAccountId();

        String id = jobId(member, request, window);
        Map<String, String> job = jobs.read("fds", id);
        if (job.isEmpty()) {
            long submitted = jobs.submit("fds", id, transactions.load(requestNo, accountId));
            if (submitted > 0) {
                // Record-only. It waits for the V2 result elsewhere and checks detected transfers only.
                shadow.ifPresent(check -> check.offer(id, requestNo, accountId));
                return TransferErrorCode.FDS_PENDING;
            }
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
