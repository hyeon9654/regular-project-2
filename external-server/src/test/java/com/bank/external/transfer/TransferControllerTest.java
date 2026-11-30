package com.bank.external.transfer;

import com.bank.external.common.exception.GlobalExceptionHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.util.List;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

// MockMvc는 HTTP 요청을 메모리에서 처리한다. 실제 서버, DB, JWT 발급/검증 필터는 실행하지 않는다.
// principal은 기존 JWT 필터가 인증한 뒤 Controller에 넘기는 회원 정보를 대신한다.
class TransferControllerTest {
    private TransferRepository repository;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        repository = mock(TransferRepository.class);
        TransferController controller = new TransferController(new TransferService(repository));
        mvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @Test
    void validDepositAndWithdrawalAre503WithoutDatabaseAccess() throws Exception {
        for (String type : new String[]{"입금", "출금"}) {
            mvc.perform(post("/api/customer/transfers").principal(customer("7"))
                            .contentType(MediaType.APPLICATION_JSON).content(body(type, "1000")))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.code").value("CORE_NOT_CONNECTED"));
        }
        verifyNoInteractions(repository);
    }

    @Test
    void transferAndInvalidAmountsAre400() throws Exception {
        mvc.perform(post("/api/customer/transfers").principal(customer("7"))
                        .contentType(MediaType.APPLICATION_JSON).content(body("이체", "1000")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST_TYPE"));
        for (String amount : new String[]{"0", "-1", "1.01", "1000000000000000000"}) {
            mvc.perform(post("/api/customer/transfers").principal(customer("7"))
                            .contentType(MediaType.APPLICATION_JSON).content(body("출금", amount)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_AMOUNT"));
        }
        verifyNoInteractions(repository);
    }

    @Test
    void missingBodyFieldsAndBrokenJsonAre400() throws Exception {
        for (String json : new String[]{"{}", "{", body("입금", "null")}) {
            mvc.perform(post("/api/customer/transfers").principal(customer("7"))
                            .contentType(MediaType.APPLICATION_JSON).content(json))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_INPUT"));
        }
        verifyNoInteractions(repository);
    }

    @Test
    void missingLoginBadSubjectAndStaffAreRejected() throws Exception {
        mvc.perform(get("/api/customer/transfers/RQ-TEST-1"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        for (String subject : new String[]{"not-a-number", "0", "-1", "9223372036854775808"}) {
            mvc.perform(get("/api/customer/transfers/RQ-TEST-1").principal(customer(subject)))
                    .andExpect(status().isUnauthorized());
        }
        Authentication staff = new UsernamePasswordAuthenticationToken("7", "test-only",
                List.of(new SimpleGrantedAuthority("ROLE_STAFF")));
        mvc.perform(get("/api/customer/transfers/RQ-TEST-1").principal(staff))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
        verifyNoInteractions(repository);
    }

    @Test
    void readUsesAuthenticatedMemberInsteadOfSuppliedMemberParameter() throws Exception {
        when(repository.findOwnedRequest("RQ-TEST-1", 7L)).thenReturn(
                new TransferEntity("RQ-TEST-1", 1L, "입금", BigDecimal.TEN));
        mvc.perform(get("/api/customer/transfers/RQ-TEST-1").principal(customer("7"))
                        .param("memberId", "999"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.requestNo").value("RQ-TEST-1"))
                .andExpect(jsonPath("$.status").value("처리중"));
        verify(repository).findOwnedRequest("RQ-TEST-1", 7L);
    }

    @Test
    void foreignOrMissingRequestAndAccountAre404() throws Exception {
        mvc.perform(get("/api/customer/transfers/RQ-OTHER").principal(customer("7")))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/customer/transfers").principal(customer("7")).param("accountId", "99"))
                .andExpect(status().isNotFound());
        verify(repository, never()).findOwnedRequests(anyLong(), anyLong(), anyInt(), anyLong());
    }

    @Test
    void invalidOrMissingQueryParametersAre400() throws Exception {
        mvc.perform(get("/api/customer/transfers").principal(customer("7")))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/customer/transfers").principal(customer("7")).param("accountId", "abc"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/customer/transfers").principal(customer("7"))
                        .param("accountId", "1").param("page", "999999999999999"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/customer/transfers").principal(customer("7"))
                        .param("accountId", "1").param("size", "101"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(repository);
    }

    @Test
    void ownedEmptyAccountReturnsEmptyList() throws Exception {
        when(repository.countOwnedAccount(1L, 7L)).thenReturn(1L);
        when(repository.findOwnedRequests(1L, 7L, 20, 0L)).thenReturn(List.of());
        mvc.perform(get("/api/customer/transfers").principal(customer("7")).param("accountId", "1"))
                .andExpect(status().isOk()).andExpect(content().string("[]"));
    }

    private Authentication customer(String memberId) {
        return new UsernamePasswordAuthenticationToken(memberId, "test-only",
                List.of(new SimpleGrantedAuthority("ROLE_CUSTOMER")));
    }

    private String body(String type, String amount) {
        return "{\"requestNo\":\"RQ-TEST-1\",\"accountId\":1,\"requestType\":\"" + type
                + "\",\"amount\":" + amount + "}";
    }
}
