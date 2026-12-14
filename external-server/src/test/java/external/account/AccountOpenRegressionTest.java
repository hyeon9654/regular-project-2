
package external.account;

import external.account.dto.AccountOpenRequest;
import external.account.dto.InternalAccountRequest;
import external.account.dto.InternalAccountResponse;
import external.auth.PinCheckService;
import external.idcard.FaceService;
import external.idcard.IdCardCopyService;
import external.idcard.IdCardStore;
import external.queue.BusyStore;
import external.queue.QueueTypes;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AccountOpenRegressionTest {

    @Test
    void existingOpenFlowStillChecksPinAndSendsOnlyPasswordHash() {

        var pin = mock(PinCheckService.class);
        var encoder = mock(PasswordEncoder.class);
        var sender = mock(AccountSendService.class);
        var idCard = mock(IdCardStore.class);
        var face = mock(FaceService.class);
        var copy = mock(IdCardCopyService.class);
        var busy = mock(BusyStore.class);

        when(idCard.isDone(7L)).thenReturn(true);
        when(face.isDone(7L)).thenReturn(true);
        when(copy.findReady(7L)).thenReturn(Optional.empty());
        when(encoder.encode("2580")).thenReturn("fixture-hash");

        when(busy.start(
                eq(QueueTypes.OPEN_ACCOUNT),
                eq(7L),
                anyString()
        )).thenReturn(true);

        when(sender.submitAccount(
                anyString(),
                eq(new InternalAccountRequest(7L, "fixture-hash"))
        )).thenReturn(Optional.of(
                new InternalAccountResponse(123L, "110-123")
        ));

        var service = new AccountService(
                pin, encoder, sender, idCard, face, copy, busy
        );

        var result = service.openAccount(
                7L,
                new AccountOpenRequest("246810", "2580")
        );

        assertEquals("110-123", result.accountNo());
        assertEquals(0, result.balance());

        verify(pin).checkPin(7L, "246810");

        verify(sender).submitAccount(
                anyString(),
                eq(new InternalAccountRequest(7L, "fixture-hash"))
        );

        verify(busy).finish(QueueTypes.OPEN_ACCOUNT, 7L);
        verify(idCard).deleteAll(7L);
        verify(face).deleteDone(7L);
    }
}
