package external.transfer;

import external.common.exception.GlobalExceptionHandler;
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
    @Test
    void balanceCopyRejectsInvalidIdentityAndAccountBeforeReadingDb() throws Exception {
        String path = "/api/customer/transfers/accounts/1/balance/copy";
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        mvc.perform(get(path).principal(new UsernamePasswordAuthenticationToken("7", "",
                        List.of(new SimpleGrantedAuthority("ROLE_STAFF")))))
                .andExpect(status().isForbidden());
        for (String id : List.of("0", "-1", "abc", "9223372036854775808")) {
            mvc.perform(get("/api/customer/transfers/accounts/" + id + "/balance/copy").principal(customer("7")))
                    .andExpect(status().isBadRequest());
        }
        verifyNoInteractions(repository);
    }

    @Test
    void balanceCopyReportsTransactionConnectionFailureWithoutCoreFallback() throws Exception {
        TransferService service = mock(TransferService.class);
        when(service.balanceCopy(7L, 1L)).thenThrow(
                new org.springframework.transaction.CannotCreateTransactionException("fixture connection unavailable"));
        MockMvc isolated = MockMvcBuilders.standaloneSetup(new TransferController(service))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
        isolated.perform(get("/api/customer/transfers/accounts/1/balance/copy").principal(customer("7")))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("BALANCE_COPY_UNAVAILABLE"));
        verify(service).balanceCopy(7L, 1L);
        verifyNoMoreInteractions(service);
    }

    private TransferRepository repository;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        // Controller·Service는 실제 객체로 만들고, Repository만 테스트용 객체로 연결한다.
        // 공통 예외 처리기도 연결해 HTTP 상태와 에러 JSON을 함께 확인할 수 있게 한다.
        repository = mock(TransferRepository.class);
        TransferController controller = new TransferController(new TransferService(repository, java.util.Optional.empty(), java.util.Optional.empty()));
        mvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    // 정상 입력은 원장 연동 전이므로 503이다. verifyNoInteractions로 Repository 호출도 없었는지 확인한다.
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
    void unsupportedTypesAndInvalidAmountsAre400() throws Exception {
        mvc.perform(post("/api/customer/transfers").principal(customer("7"))
                        .contentType(MediaType.APPLICATION_JSON).content(body("타행이체", "1000")))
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

    // 필수 값 검증 실패와 JSON 변환 실패가 모두 공통 INVALID_INPUT 응답으로 바뀌는지 확인한다.
    @Test
    void validInternalTransferStaysBlockedAndInvalidAccountNumbersAreRejected() throws Exception {
        mvc.perform(post("/api/customer/transfers").principal(customer("7"))
                        .contentType(MediaType.APPLICATION_JSON).content(transferBody("110-234-567890")))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("CORE_NOT_CONNECTED"));
        for (String json : List.of(body("이체", "1000"), transferBody("110--234"), transferBody(" 110-234"))) {
            mvc.perform(post("/api/customer/transfers").principal(customer("7"))
                            .contentType(MediaType.APPLICATION_JSON).content(json))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_TO_ACCOUNT_NO"));
        }
        mvc.perform(post("/api/customer/transfers").principal(customer("7"))
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"requestNo":"RQ-TEST-1","accountId":1,"requestType":"이체",
                                 "amount":1000,"toAccountNo":"110-234-567890","toBank":"타행"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST_TYPE"));
        verifyNoInteractions(repository);
    }

    // 필수 값 검증 실패와 JSON 변환 실패가 모두 공통 INVALID_INPUT 응답으로 바뀌는지 확인한다.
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

    // 요청 쿼리에 회원 번호 999를 넣어도 Repository에는 인증된 회원 번호 7이 전달되어야 한다.
    @Test
    void readUsesAuthenticatedMemberInsteadOfSuppliedMemberParameter() throws Exception {
        when(repository.findOwnedRequest("RQ-TEST-1", 7L)).thenReturn(
                new TransferEntity("RQ-TEST-1", 1L, "입금", BigDecimal.TEN));
        mvc.perform(get("/api/customer/transfers/RQ-TEST-1").principal(customer("7"))
                        .param("memberId", "999"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.requestNo").value("RQ-TEST-1"))
                .andExpect(jsonPath("$.status").value("처리중"))
                .andExpect(jsonPath("$.toAccountNo").doesNotHaveJsonPath());
        verify(repository).findOwnedRequest("RQ-TEST-1", 7L);
    }

    @Test
    void ownedTransferShowsRecipientAccountNumberInDetailAndList() throws Exception {
        TransferEntity transfer = new TransferEntity("RQ-TEST-1", 1L, "이체", BigDecimal.TEN, "110-234-567890");
        when(repository.findOwnedRequest("RQ-TEST-1", 7L)).thenReturn(transfer);
        when(repository.countOwnedAccount(1L, 7L)).thenReturn(1L);
        when(repository.findOwnedRequests(1L, 7L, 20, 0L)).thenReturn(List.of(transfer));

        mvc.perform(get("/api/customer/transfers/RQ-TEST-1").principal(customer("7")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.requestType").value("이체"))
                .andExpect(jsonPath("$.toAccountNo").value("110-234-567890"));
        mvc.perform(get("/api/customer/transfers").principal(customer("7")).param("accountId", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].toAccountNo").value("110-234-567890"));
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

    // 본인 계좌를 찾았고 요청 내역만 없는 경우, 정상 응답과 빈 배열을 기대한다.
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

    private String transferBody(String toAccountNo) {
        return """
                {"requestNo":"RQ-TEST-1","accountId":1,"requestType":"이체","amount":1000,"toAccountNo":"%s"}
                """.formatted(toAccountNo);
    }
}
