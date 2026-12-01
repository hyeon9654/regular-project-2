package com.bank.internal.ledger;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.Optional;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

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

    private MockMvc mvc(Optional<LedgerCallerVerifier> callerVerifier) {
        return MockMvcBuilders.standaloneSetup(new LedgerController(service, callerVerifier)).build();
    }
}
