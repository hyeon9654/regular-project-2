package internal.ledger;

import internal.queue.QueueMessage;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class LedgerRestrictionHandlerTest {
    private final LedgerRestrictionService service = mock(LedgerRestrictionService.class);
    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    void applyUsesTheBusinessCommandIdAndVerifiedMemberContext() {
        var command = new LedgerRestrictionService.Command(LedgerRestrictionService.Action.FREEZE,
                1L, "FD-1", "RQ-1", null, null, null);
        var result = new LedgerRestrictionService.Result(new LedgerRestrictionService.Restriction(
                5L, "EX-1", 1L, "동결", "FD-1", null, "00000001", "00000002", null), true);
        when(service.apply(7L, "EX-1", command)).thenReturn(result);
        var request = new LedgerRestrictionHandler.Request("APPLY", "EX-1", null, null, command);
        var reply = new LedgerRestrictionHandler(service, json, true)
                .handle(new QueueMessage("transport-id", "LEDGER_RESTRICTION", 7L, json.writeValueAsString(request), 0));
        assertEquals(200, reply.status());
        assertEquals(result, json.readValue(reply.body(), LedgerRestrictionService.Result.class));
    }

    @Test
    void disabledWritesAndMissingMemberCannotApplyRestrictions() {
        var disabled = new LedgerRestrictionHandler(service, json, false);
        var request = new QueueMessage("id", "LEDGER_RESTRICTION", 7L, """
                {"operation":"APPLY","commandId":"EX-1"}
                """, 0);
        assertEquals("LEDGER_NOT_READY", disabled.handle(request).code());
        var enabled = new LedgerRestrictionHandler(service, json, true);
        assertEquals("INVALID_INPUT", enabled.handle(new QueueMessage("id", "LEDGER_RESTRICTION",
                null, request.body(), 0)).code());
        verifyNoInteractions(service);
    }

    @Test
    void missingLedgerResultKeepsTheNotFoundCode() {
        when(service.read(eq(7L), eq("RL-1"))).thenThrow(new LedgerException(LedgerErrorCode.NOT_FOUND));
        var reply = new LedgerRestrictionHandler(service, json, false).handle(new QueueMessage(
                "id", "LEDGER_RESTRICTION", 7L, """
                {"operation":"READ","commandId":"RL-1"}
                """, 0));
        assertEquals(404, reply.status());
        assertEquals("NOT_FOUND", reply.code());
    }
}
