package external.transfer;

import external.ai.AiJobs;
import external.common.exception.BusinessException;
import external.transfer.dto.TransferCreateRequest;
import external.transfer.fds.FdsPredictionResult;
import external.transfer.fds.FdsTransactions;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;

@Component
@RequiredArgsConstructor
class FdsClient implements TransferRiskCheck {
    private final AiJobs jobs;
    private final JsonMapper json;
    private final FdsTransactions transactions;

    @Override
    public void requireApproval(TransferCreateRequest request) {
        TransferErrorCode outcome;
        try {
            outcome = jobs.enabled() ? check(request) : TransferErrorCode.FDS_UNAVAILABLE;
        } catch (RuntimeException error) {
            outcome = TransferErrorCode.FDS_UNAVAILABLE;
        }
        throw new BusinessException(outcome);
    }

    private TransferErrorCode check(TransferCreateRequest request) {
        String requestNo = request.getRequestNo();
        // The raw-history payload uses a different id from the old amount-only job.
        String id = UUID.nameUUIDFromBytes(("transaction-history:" + requestNo)
                .getBytes(StandardCharsets.UTF_8)).toString();
        Map<String, String> job = jobs.read("fds", id);
        if (job.isEmpty()) {
            long submitted = jobs.submit("fds", id, transactions.load(requestNo, request.getAccountId()));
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
                // Scores and classifications are collected in validation mode. Hold the transfer.
                return TransferErrorCode.FDS_PENDING;
            }
        }
        return TransferErrorCode.FDS_UNAVAILABLE;
    }
}
