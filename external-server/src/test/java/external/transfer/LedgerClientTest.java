package external.transfer;

import external.common.exception.BusinessException;
import external.common.exception.InternalErrorCode;
import external.queue.LedgerQueue;
import external.queue.QueueAnswerException;
import external.queue.QueueReply;
import external.queue.QueueTypes;
import external.transfer.dto.TransferCreateRequest;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class LedgerClientTest {

    @Test
    void restrictionBusyRequiresExactQueueStatus() {
        for (int status : List.of(503, 409, 500)) {
            var queue = mock(LedgerQueue.class);
            when(queue.submit(anyString(), any(), any(), any(), any())).thenThrow(
                    new QueueAnswerException(new QueueReply(status, "RESTRICTION_BUSY", null, null)));
            var error = assertThrows(BusinessException.class, () -> new LedgerClient(queue).post(7L, request()));
            assertEquals(status == 503 ? TransferErrorCode.RESTRICTION_BUSY : TransferErrorCode.RESULT_UNCONFIRMED,
                    error.getErrorCode());
        }
    }

    private TransferCreateRequest request() {
        var request = new TransferCreateRequest();
        request.setRequestNo("RQ-AUTH"); request.setAccountId(1L); request.setAccountPassword("4937");
        return request;
    }

    @Test
    void accountAuthenticationErrorsRequireExactStatusAndExplicitCredentialEnvelope() {
        for (int status : List.of(403, 401, 500)) {
            var queue = mock(LedgerQueue.class);
            when(queue.submit(anyString(), eq(QueueTypes.SEND_MONEY), eq(7L), any(), any()))
                    .thenThrow(new QueueAnswerException(new QueueReply(status, "ACCOUNT_PASSWORD_MISMATCH", null, null)));
            var error = assertThrows(BusinessException.class, () -> new LedgerClient(queue).post(7L, request()));
            assertEquals(status == 403 ? TransferErrorCode.ACCOUNT_PASSWORD_MISMATCH : TransferErrorCode.RESULT_UNCONFIRMED,
                    error.getErrorCode());                                   // 이름과 숫자가 둘 다 맞아야 비밀번호 틀림으로 봄

            ArgumentCaptor<Object> body = ArgumentCaptor.forClass(Object.class);
            verify(queue).submit(anyString(), eq(QueueTypes.SEND_MONEY), eq(7L), body.capture(), any());
            var json = JsonMapper.builder().build().readTree(JsonMapper.builder().build().writeValueAsString(body.getValue()));
            assertEquals("4937", json.get("accountPassword").asString());     // 비밀번호는 본문에만 담김
            assertEquals("RQ-AUTH", json.get("requestNo").asString());
            assertFalse(json.has("memberId"));                                // 회원 번호는 본문이 아니라 큐 메시지 칸으로
            assertFalse(json.has("passwordHash"));
            assertEquals("AuthenticatedTransfer[redacted]", body.getValue().toString()); // 로그에 비밀번호가 안 찍힘
        }
    }

    @Test
    void unknownOrMissingQueueAnswerIsAlwaysUnconfirmed() {
        // 돈이 나갔을 수도 있는 경우는 모두 RESULT_UNCONFIRMED 여야 TransferExecution 이 거절로 적지 않는다.
        var late = mock(LedgerQueue.class);
        when(late.submit(anyString(), any(), any(), any(), any())).thenReturn(Optional.empty()); // 5초 안에 안 끝남
        var down = mock(LedgerQueue.class);
        when(down.submit(anyString(), any(), any(), any(), any()))
                .thenThrow(new BusinessException(InternalErrorCode.LEDGER_DOWN));                // 스트림에 못 씀
        var broken = mock(LedgerQueue.class);
        when(broken.submit(anyString(), any(), any(), any(), any()))
                .thenThrow(new BusinessException(InternalErrorCode.LEDGER_BAD_ANSWER));          // 답이 깨짐
        for (LedgerQueue queue : List.of(late, down, broken)) {
            var error = assertThrows(BusinessException.class, () -> new LedgerClient(queue).post(7L, request()));
            assertEquals(TransferErrorCode.RESULT_UNCONFIRMED, error.getErrorCode());
        }
    }

    @Test
    void eachSendUsesNewQueueId() {
        // 같은 requestNo 를 다시 보내도 큐 번호는 새로 → 이전 시도의 늦은 답을 잘못 받지 않음
        var queue = mock(LedgerQueue.class);
        when(queue.submit(anyString(), any(), any(), any(), any())).thenReturn(Optional.empty());
        var client = new LedgerClient(queue);
        assertThrows(BusinessException.class, () -> client.post(7L, request()));
        assertThrows(BusinessException.class, () -> client.post(7L, request()));
        ArgumentCaptor<String> ids = ArgumentCaptor.forClass(String.class);
        verify(queue, times(2)).submit(ids.capture(), any(), any(), any(), any());
        assertNotEquals(ids.getAllValues().get(0), ids.getAllValues().get(1));
    }
}
