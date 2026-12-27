package external.credit;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import external.queue.*;
import external.member.dto.MyInfoResponse;
import external.sms.SmsSender;
import java.util.*;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;

/** No provider instance/network: SmsSender and profile queue are mocked. */
class CreditAgreementSmsIntegrationTest {
 CreditAgreementSmsService.Request request(String purpose){return new CreditAgreementSmsService.Request(7,UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),purpose,"123456");}
 @Test void disabledByDefaultDoesNotReadOrSend(){var q=mock(LedgerQueue.class);var s=mock(SmsSender.class);var service=new CreditAgreementSmsService(Optional.of(q),Optional.of(s),new MockEnvironment());assertThrows(CreditIdentityClient.Failure.class,()->service.send(request("FINK_CREDIT_AGREEMENT")));verifyNoInteractions(q,s);}
 @Test void purposeAndServerOwnedRecipientAreEnforced(){var q=mock(LedgerQueue.class);var s=mock(SmsSender.class);var service=new CreditAgreementSmsService(Optional.of(q),Optional.of(s),new MockEnvironment().withProperty("credit.platform.sms-enabled","true"));assertThrows(CreditIdentityClient.Failure.class,()->service.send(request("SIGNUP")));verifyNoInteractions(s);when(q.ask(eq(QueueTypes.FIND_PROFILE),eq(7L),isNull(),eq(MyInfoResponse.class))).thenReturn(new MyInfoResponse("fixture","fixture","01000000000",null,null));var r=request("FINK_CREDIT_AGREEMENT");assertEquals(r.challengeId().toString(),service.send(r).get("challengeId"));verify(s).sendCreditAgreement(eq("01000000000"),anyString());doThrow(new RuntimeException("provider detail must not escape")).when(s).sendCreditAgreement(anyString(),anyString());var failure=assertThrows(CreditIdentityClient.Failure.class,()->service.send(r));assertEquals("CREDIT_SMS_UNCONFIRMED",failure.code);assertFalse(failure.getMessage().contains("provider detail"));}
}
