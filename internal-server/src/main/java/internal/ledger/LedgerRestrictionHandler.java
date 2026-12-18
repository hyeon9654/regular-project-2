package internal.ledger;

import internal.queue.QueueHandler;
import internal.queue.QueueMessage;
import internal.queue.QueueReply;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

@Component
class LedgerRestrictionHandler implements QueueHandler {
    private final LedgerRestrictionService restrictions;
    private final JsonMapper json;
    private final boolean writeEnabled;

    LedgerRestrictionHandler(LedgerRestrictionService restrictions, JsonMapper json,
                             @Value("${fink.ledger.write.enabled:false}") boolean writeEnabled) {
        this.restrictions = restrictions;
        this.json = json;
        this.writeEnabled = writeEnabled;
    }

    record Request(String operation, String commandId, Long accountId, String caseNo,
                   LedgerRestrictionService.Command command) {}

    @Override
    public String type() {
        return "LEDGER_RESTRICTION";
    }

    @Override
    public QueueReply handle(QueueMessage message) {
        if (message.memberId() == null || message.memberId() <= 0 || message.body() == null) {
            return failure(LedgerErrorCode.INVALID_INPUT);
        }
        Request request;
        try {
            request = json.readValue(message.body(), Request.class);
        } catch (JacksonException error) {
            return failure(LedgerErrorCode.INVALID_INPUT);
        }
        if (request == null || request.operation() == null) return failure(LedgerErrorCode.INVALID_INPUT);
        long member = message.memberId();
        try {
            var result = switch (request.operation()) {
                case "APPLY" -> {
                    if (!writeEnabled) throw new LedgerException(LedgerErrorCode.LEDGER_NOT_READY);
                    yield restrictions.apply(member, request.commandId(), request.command());
                }
                case "READ" -> restrictions.read(member, request.commandId());
                case "ACTIVE" -> {
                    if (request.accountId() == null) throw new LedgerException(LedgerErrorCode.INVALID_INPUT);
                    yield restrictions.active(member, request.accountId(), request.caseNo());
                }
                default -> throw new LedgerException(LedgerErrorCode.INVALID_INPUT);
            };
            return QueueReply.ok(200, json.writeValueAsString(result));
        } catch (LedgerException error) {
            return failure(error.getErrorCode());
        }
    }

    private QueueReply failure(LedgerErrorCode code) {
        return new QueueReply(code.getStatus().value(), code.name(), code.getMessage(), null);
    }
}
