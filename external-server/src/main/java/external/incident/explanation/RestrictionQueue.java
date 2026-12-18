package external.incident.explanation;

import external.queue.LedgerQueue;
import external.queue.QueueAnswerException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.Optional;

@Component
@RequiredArgsConstructor
class RestrictionQueue {
    private static final String TYPE = "LEDGER_RESTRICTION";
    private final LedgerQueue queue;

    record RestrictionCommand(String action, long accountId, String caseNo, String requestNo,
                              Long targetRestrictionId, String registeredBy, String approvedBy) {}
    record Restriction(long restrictionId, String recordNo, long accountId, String action, String caseNo,
                       Long releasesId, String registeredBy, String approvedBy, LocalDateTime appliedAt) {}
    record RestrictionResult(Restriction restriction, Boolean accountFrozen) {}
    record Request(String operation, String commandId, Long accountId, String caseNo, RestrictionCommand command) {}

    RestrictionResult applyRestriction(long member, String id, RestrictionCommand command) {
        return ask(member, new Request("APPLY", id, null, null, command));
    }

    Optional<RestrictionResult> restrictionResult(long member, String id) {
        try {
            return Optional.of(ask(member, new Request("READ", id, null, null, null)));
        } catch (QueueAnswerException error) {
            if (error.getStatus() == 404 && "NOT_FOUND".equals(error.getCode())) return Optional.empty();
            throw error;
        }
    }

    RestrictionResult activeRestriction(long member, long account, String caseNo) {
        return ask(member, new Request("ACTIVE", null, account, caseNo, null));
    }

    private RestrictionResult ask(long member, Request request) {
        // 전송 ID는 매번 바꾸고 원장의 중복 방지용 commandId는 동일하게 유지한다.
        return queue.ask(TYPE, member, request, RestrictionResult.class);
    }
}
