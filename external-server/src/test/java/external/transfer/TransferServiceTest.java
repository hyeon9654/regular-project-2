package external.transfer;

import external.common.exception.BusinessException;
import external.common.exception.CommonErrorCode;
import external.transfer.dto.TransferCreateRequest;
import external.transfer.dto.TransferReadResponse;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import external.transfer.dto.LedgerResult;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

// mock은 DB 대신 사용하는 테스트용 객체다. 실제 DB 접속이나 Spring 서버 실행은 없다.
class TransferServiceTest {
    private final TransferRepository repository = mock(TransferRepository.class);
    private final TransferService service = new TransferService(repository, Optional.empty(), Optional.empty());

    @Test
    void validAndRepeatedCreatesReturn503WithoutAnyDatabaseWork() {
        TransferCreateRequest request = request();
        for (int i = 0; i < 2; i++) {
            BusinessException error = assertThrows(BusinessException.class, () -> service.create(7L, request));
            assertEquals(TransferErrorCode.CORE_NOT_CONNECTED, error.getErrorCode());
            assertEquals(HttpStatus.SERVICE_UNAVAILABLE, error.getErrorCode().getStatus());
        }
        verifyNoInteractions(repository);
    }

    @Test
    void invalidCreateIsRejectedBefore503() {
        TransferCreateRequest request = request();
        request.setRequestType("타행이체");
        BusinessException error = assertThrows(BusinessException.class, () -> service.create(7L, request));
        assertEquals(TransferErrorCode.INVALID_REQUEST_TYPE, error.getErrorCode());
        verifyNoInteractions(repository);
    }

    @Test
    void missingMemberAndMissingBodyNeverReachDatabase() {
        BusinessException unauthenticated = assertThrows(BusinessException.class, () -> service.create(null, request()));
        assertEquals(CommonErrorCode.UNAUTHORIZED, unauthenticated.getErrorCode());
        BusinessException missingBody = assertThrows(BusinessException.class, () -> service.create(7L, null));
        assertEquals(CommonErrorCode.INVALID_INPUT, missingBody.getErrorCode());
        assertThrows(BusinessException.class, () -> service.read(0L, "RQ-TEST-1"));
        assertThrows(BusinessException.class, () -> service.readList(null, 1L, 0, 20));
        verifyNoInteractions(repository);
    }

    // when으로 조회할 때 돌려줄 엔티티를 정하고, verify로 실제 조회에 쓰인 인자를 확인한다.
    @Test
    void detailLookupAlwaysIncludesLoggedInMember() {
        TransferEntity entity = new TransferEntity("RQ-TEST-1", 1L, "입금", BigDecimal.TEN);
        when(repository.findOwnedRequest("RQ-TEST-1", 7L)).thenReturn(entity);
        TransferReadResponse response = service.read(7L, "RQ-TEST-1");
        assertEquals("RQ-TEST-1", response.getRequestNo());
        assertEquals("처리중", response.getStatus());
        assertNull(response.getResultTxNo());
        verify(repository).findOwnedRequest("RQ-TEST-1", 7L);
    }

    @Test
    void anotherMembersOrMissingRequestReturnsSameNotFound() {
        when(repository.findOwnedRequest("RQ-OTHER", 7L)).thenReturn(null);
        BusinessException error = assertThrows(BusinessException.class, () -> service.read(7L, "RQ-OTHER"));
        assertEquals(TransferErrorCode.RESOURCE_NOT_FOUND, error.getErrorCode());
        verify(repository).findOwnedRequest("RQ-OTHER", 7L);
    }

    // 소유 계좌 조회가 0건이면 404를 반환하며, never()로 목록 조회를 건너뛰었는지 확인한다.
    @Test
    void anotherMembersOrMissingAccountCannotReachListLookup() {
        when(repository.countOwnedAccount(2L, 7L)).thenReturn(0L);
        BusinessException error = assertThrows(BusinessException.class, () -> service.readList(7L, 2L, 0, 20));
        assertEquals(TransferErrorCode.RESOURCE_NOT_FOUND, error.getErrorCode());
        verify(repository, never()).findOwnedRequests(anyLong(), anyLong(), anyInt(), anyLong());
    }

    // page=1, size=20에서 두 번째 페이지의 offset 20이 전달되고, 조회 결과가 DTO로 변환되는지 확인한다.
    @Test
    void ownedListUsesBoundedPaginationAndConvertsDtos() {
        when(repository.countOwnedAccount(1L, 7L)).thenReturn(1L);
        when(repository.findOwnedRequests(1L, 7L, 20, 20L)).thenReturn(List.of(
                new TransferEntity("RQ-TEST-1", 1L, "입금", BigDecimal.TEN),
                new TransferEntity("RQ-TEST-2", 1L, "출금", BigDecimal.ONE)));
        List<TransferReadResponse> result = service.readList(7L, 1L, 1, 20);
        assertEquals(2, result.size());
        assertEquals("입금", result.get(0).getRequestType());
        assertEquals("출금", result.get(1).getRequestType());
        verify(repository).findOwnedRequests(1L, 7L, 20, 20L);
    }

    // 페이지 번호가 int 최댓값이어도 계산 결과 214748364700을 long 인자로 전달해야 한다.
    @Test
    void largePageDoesNotOverflowIntOffsetAndEmptyOwnedListIsAllowed() {
        when(repository.countOwnedAccount(1L, 7L)).thenReturn(1L);
        when(repository.findOwnedRequests(1L, 7L, 100, 214748364700L)).thenReturn(List.of());
        assertTrue(service.readList(7L, 1L, Integer.MAX_VALUE, 100).isEmpty());
        verify(repository).findOwnedRequests(1L, 7L, 100, 214748364700L);
    }

    @Test
    void invalidPaginationAndIdentifiersDoNotReachDatabase() {
        assertThrows(BusinessException.class, () -> service.readList(7L, 1L, -1, 20));
        assertThrows(BusinessException.class, () -> service.readList(7L, 1L, 0, 0));
        assertThrows(BusinessException.class, () -> service.readList(7L, 1L, 0, 101));
        assertThrows(BusinessException.class, () -> service.readList(7L, -1L, 0, 20));
        assertThrows(BusinessException.class, () -> service.read(7L, " "));
        verifyNoInteractions(repository);
    }

    @Test
    void ledgerReadsUseAuthenticatedMemberWithoutAServiceAccountCopyOrJournal() {
        LedgerClient client = mock(LedgerClient.class);
        TransferService reads = new TransferService(repository, Optional.empty(), Optional.of(client));
        LedgerResult entry = new LedgerResult();
        when(client.balance(7L, 1L)).thenReturn(entry);
        when(client.history(7L, 1L, null, 20)).thenReturn(List.of(entry));

        assertSame(entry, reads.balance(7L, 1L));
        assertEquals(List.of(entry), reads.history(7L, 1L, null, 20));
        verifyNoInteractions(repository);
    }

    @Test
    void receiptReadsFailClosedWhenTheOwnershipColumnsAreUnavailable() {
        when(repository.missingAccountProjection()).thenReturn(true);
        assertEquals(TransferErrorCode.TRANSFER_STORE_NOT_READY,
                assertThrows(BusinessException.class, () -> service.read(7L, "RQ-1")).getErrorCode());
        assertEquals(TransferErrorCode.TRANSFER_STORE_NOT_READY,
                assertThrows(BusinessException.class, () -> service.readList(7L, 1L, 0, 20)).getErrorCode());
        verify(repository, never()).findOwnedRequest(anyString(), anyLong());
        verify(repository, never()).findOwnedRequests(anyLong(), anyLong(), anyInt(), anyLong());
    }

    @Test
    void enablingOnlyTheHttpClientCannotSubmitATransaction() {
        LedgerClient client = mock(LedgerClient.class);
        TransferService reads = new TransferService(repository, Optional.empty(), Optional.of(client));
        assertEquals(TransferErrorCode.TRANSFER_STORE_NOT_READY,
                assertThrows(BusinessException.class, () -> reads.create(7L, request())).getErrorCode());
        verifyNoInteractions(repository, client);
    }

    // 승인번호 없는 입금은 교육용 입금 설정을 켠 서버에서만 원장으로 보낸다 , 빈 번호는 언제나 막는다
    @Test
    void depositWithoutReferenceNeedsTheEducationalSetting() {
        TransferExecution execution = mock(TransferExecution.class);
        TransferService writes = new TransferService(repository, Optional.of(execution), Optional.empty());
        TransferCreateRequest deposit = request();
        assertEquals(CommonErrorCode.INVALID_INPUT,
                assertThrows(BusinessException.class, () -> writes.create(7L, deposit)).getErrorCode());
        verifyNoInteractions(execution);

        org.springframework.test.util.ReflectionTestUtils.setField(writes, "educationalDeposit", true);
        writes.create(7L, deposit);
        verify(execution).submit(7L, deposit);
        TransferCreateRequest blank = request();
        blank.setDepositReference(" ");
        assertThrows(BusinessException.class, () -> writes.create(7L, blank));
        TransferCreateRequest withdrawal = request();
        withdrawal.setRequestType("출금");
        withdrawal.setDepositReference("REFERENCE");
        assertThrows(BusinessException.class, () -> writes.create(7L, withdrawal));
        verifyNoMoreInteractions(execution);
    }

    private TransferCreateRequest request() {
        TransferCreateRequest request = new TransferCreateRequest();
        request.setRequestNo("RQ-TEST-1");
        request.setAccountId(1L);
        request.setRequestType("입금");
        request.setAmount(BigDecimal.TEN);
        return request;
    }
}
