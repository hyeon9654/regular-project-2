package com.bank.external.transfer;

import com.bank.external.common.exception.BusinessException;
import com.bank.external.common.exception.CommonErrorCode;
import com.bank.external.transfer.dto.TransferCreateRequest;
import com.bank.external.transfer.dto.TransferReadResponse;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

// mock은 DB 대신 사용하는 테스트용 객체다. 실제 DB 접속이나 Spring 서버 실행은 없다.
class TransferServiceTest {
    private final TransferRepository repository = mock(TransferRepository.class);
    private final TransferService service = new TransferService(repository);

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
        request.setRequestType("이체");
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

    @Test
    void anotherMembersOrMissingAccountCannotReachListLookup() {
        when(repository.countOwnedAccount(2L, 7L)).thenReturn(0L);
        BusinessException error = assertThrows(BusinessException.class, () -> service.readList(7L, 2L, 0, 20));
        assertEquals(TransferErrorCode.RESOURCE_NOT_FOUND, error.getErrorCode());
        verify(repository, never()).findOwnedRequests(anyLong(), anyLong(), anyInt(), anyLong());
    }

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

    private TransferCreateRequest request() {
        TransferCreateRequest request = new TransferCreateRequest();
        request.setRequestNo("RQ-TEST-1");
        request.setAccountId(1L);
        request.setRequestType("입금");
        request.setAmount(BigDecimal.TEN);
        return request;
    }
}
