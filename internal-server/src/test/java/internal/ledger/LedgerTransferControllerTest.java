package internal.ledger;

import internal.ledger.dto.LedgerTransferRequest;
import internal.security.SecurityConfig;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import javax.security.auth.x500.X500Principal;
import java.security.cert.X509Certificate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = LedgerTransferController.class, properties = {
        "fink.ledger.transfer-mtls.enabled=true", "fink.ledger.write.enabled=true"})
@ContextConfiguration(classes = {LedgerTransferController.class, SecurityConfig.class})
class LedgerTransferControllerTest {
    private static final String BODY = """
            {"requestNo":"RQ-TEST","accountId":1,"requestType":"이체","amount":20,
             "toAccountNo":"110-2000","accountPassword":"1234"}
            """;

    @Autowired MockMvc mvc;
    @MockitoBean LedgerService ledger;

    @Test
    void deniesAnUnauthenticatedOrDifferentPeer() throws Exception {
        mvc.perform(post(SecurityConfig.TRANSFER_PATH).secure(true).header("X-Ledger-Member", "7")
                .contentType("application/json").content(BODY)).andExpect(status().isForbidden());
        mvc.perform(post(SecurityConfig.TRANSFER_PATH).secure(true).header("X-Ledger-Member", "7")
                .requestAttr("jakarta.servlet.request.X509Certificate", certificate("different-service"))
                .contentType("application/json").content(BODY)).andExpect(status().isForbidden());
        verifyNoInteractions(ledger);
    }

    @Test
    void trustedPeerPassesTransientPasswordToLedger() throws Exception {
        mvc.perform(post(SecurityConfig.TRANSFER_PATH).secure(true).header("X-Ledger-Member", "7")
                .requestAttr("jakarta.servlet.request.X509Certificate", certificate("external-server"))
                .contentType("application/json").content(BODY)).andExpect(status().isOk());
        var transfer = ArgumentCaptor.forClass(LedgerTransferRequest.class);
        verify(ledger).create(eq(7L), transfer.capture());
        assertEquals("1234", transfer.getValue().getAccountPassword());
        assertEquals("110-2000", transfer.getValue().getToAccountNo());
    }

    private X509Certificate[] certificate(String name) {
        var certificate = mock(X509Certificate.class);
        var subject = new X500Principal("CN=" + name);
        when(certificate.getSubjectX500Principal()).thenReturn(subject);
        when(certificate.getSubjectDN()).thenReturn(subject);
        return new X509Certificate[]{certificate};
    }
}
