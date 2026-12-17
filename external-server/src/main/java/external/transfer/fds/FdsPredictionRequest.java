package external.transfer.fds;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import java.util.List;

/** Raw transaction snapshot sent to the FDS worker. */
@JsonPropertyOrder({"requestNo", "current", "history"})
public record FdsPredictionRequest(String requestNo, Transaction current, List<Transaction> history) {
    // Redis compares the serialized payload when concurrent requests enqueue the same job.
    @JsonInclude(JsonInclude.Include.ALWAYS)
    @JsonPropertyOrder({"request_id", "account_id", "request_type", "amount", "to_account_no",
            "created_at", "processed_at", "status"})
    public record Transaction(
            @JsonProperty("request_id") long requestId,
            @JsonProperty("account_id") long accountId,
            @JsonProperty("request_type") String requestType,
            long amount,
            @JsonProperty("to_account_no") String recipientAlias,
            @JsonProperty("created_at") String createdAt,
            @JsonProperty("processed_at") String processedAt,
            String status) {}
}
