package internal.ledger;

import internal.ledger.dto.LedgerEntryResponse;
import internal.ledger.dto.LedgerTransferRequest;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

// 컨트롤러에서 호출자 검증에 실패하면 서비스 호출 전에 요청이 거절되는지 확인한다.
class LedgerControllerTest {
    private final LedgerService service = mock(LedgerService.class);
    private final LedgerCallerVerifier verifier = mock(LedgerCallerVerifier.class);
    private final Authentication caller = new UsernamePasswordAuthenticationToken("test-caller", null,
            List.of(new SimpleGrantedAuthority("ROLE_CUSTOMER")));

    @Test
    void noServiceVerifierMeansNoDbAccessEvenForAuthenticatedCaller() throws Exception {
        mvc(Optional.empty()).perform(get("/internal/ledger/accounts/1/balance").principal(caller))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("LEDGER_NOT_READY"));
        verifyNoInteractions(service);
    }

    @Test
    void rejectsUnverifiedCallerEvenWithCustomerRole() throws Exception {
        mvc(Optional.of(verifier)).perform(get("/internal/ledger/accounts/1/entries").principal(caller))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("UNTRUSTED_CALLER"));
        verifyNoInteractions(service);
    }

    @Test
    void historyUsesOnlyTheVerifiedMemberAndBindsPagination() throws Exception {
        when(verifier.findTrustedMemberId(caller)).thenReturn(7L);
        when(service.readHistory(7L, 1L, 5L, 2)).thenReturn(List.of());
        mvc(Optional.of(verifier)).perform(get("/internal/ledger/accounts/1/entries").principal(caller)
                        .param("memberId", "999").param("beforeEntryId", "5").param("size", "2"))
                .andExpect(status().isOk()).andExpect(content().string("[]"));
        verify(service).readHistory(7L, 1L, 5L, 2);
    }

    @Test
    void malformedBodyIs400() throws Exception {
        mvc(Optional.of(verifier)).perform(post("/internal/ledger/transfers").principal(caller)
                        .contentType(MediaType.APPLICATION_JSON).content("{"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_INPUT"));
        verifyNoInteractions(service);
    }

    @Test
    void transferRequiresTrustedServerBeforeDispatchingToService() throws Exception {
        mvc(Optional.of(verifier)).perform(post("/internal/ledger/transfers").principal(caller)
                        .contentType(MediaType.APPLICATION_JSON).content(transferBody()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("UNTRUSTED_CALLER"));
        verifyNoInteractions(service);
    }

    @Test
    void trustedTransferUsesVerifiedMemberAndReturnsBothNumbers() throws Exception {
        when(verifier.findTrustedMemberId(caller)).thenReturn(7L);
        LedgerEntry outgoing = new LedgerEntry("TX-DEBIT", 1L, "이체출금", new BigDecimal("300"),
                new BigDecimal("700"), "110-2000");
        when(service.create(eq(7L), any(LedgerTransferRequest.class)))
                .thenReturn(new LedgerEntryResponse("RQ-TRANSFER", outgoing, "TX-CREDIT"));

        mvc(Optional.of(verifier)).perform(post("/internal/ledger/transfers").principal(caller)
                        .contentType(MediaType.APPLICATION_JSON).content(transferBody()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.txNo").value("TX-DEBIT"))
                .andExpect(jsonPath("$.recipientTxNo").value("TX-CREDIT"))
                .andExpect(jsonPath("$.balanceAfter").value(700));
        ArgumentCaptor<LedgerTransferRequest> request = ArgumentCaptor.forClass(LedgerTransferRequest.class);
        verify(service).create(eq(7L), request.capture());
        assertEquals("110-2000", request.getValue().getToAccountNo());
    }

    @Test
    void validCallerCannotWriteWithTheWriteGateDisabled() throws Exception {
        when(verifier.findTrustedMemberId(caller)).thenReturn(7L);
        MockMvc readOnly = MockMvcBuilders.standaloneSetup(
                new LedgerController(service, Optional.of(verifier), false)).build();

        readOnly.perform(post("/internal/ledger/transfers").principal(caller)
                        .contentType(MediaType.APPLICATION_JSON).content(transferBody()))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("LEDGER_NOT_READY"));
        verifyNoInteractions(service);
    }

    private String transferBody() {
        return """
                {"requestNo":"RQ-TRANSFER","accountId":1,"requestType":"이체","amount":300,"toAccountNo":"110-2000"}
                """;
    }

    private MockMvc mvc(Optional<LedgerCallerVerifier> callerVerifier) {
        return MockMvcBuilders.standaloneSetup(new LedgerController(service, callerVerifier, true)).build();
    }
}
