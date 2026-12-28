package internal.ledger;

import internal.ledger.dto.LedgerEntryResponse;
import internal.ledger.dto.LedgerTransferRequest;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataAccessResourceFailureException;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

// DB 대신 모의 저장소를 연결해 각 거래 조건과 서비스의 거절 사유를 확인한다.
class LedgerServiceTest {
    @Test
    void missingDepositVerifierBlocksNewDeposit() {
        when(repository.ownsAccount(1L, 7L)).thenReturn(true);
        LedgerService noApproval = new LedgerService(repository, Optional.of(store), Optional.empty(), Optional.of(authentication));
        assertCode(LedgerErrorCode.LEDGER_NOT_READY, () -> noApproval.create(7L, request("입금", "500")));
        verify(repository, never()).insert(any());
        verify(store, never()).insert(any());
    }
    private final LedgerRepository repository = mock(LedgerRepository.class);
    private final LedgerRequestStore store = mock(LedgerRequestStore.class);
    private final LedgerDepositVerifier verifier = mock(LedgerDepositVerifier.class);
    // 엔진 단위 테스트의 명시적 인증 mock. 실제 BCrypt/실패 제한은 별도 격리 테스트로 검증한다.
    private final LedgerAccountAuthentication authentication = mock(LedgerAccountAuthentication.class);
    private final LedgerService service = new LedgerService(repository, Optional.of(store), Optional.of(verifier),
            Optional.of(authentication));

    @Test
    void authenticationFailureAndMissingVerifierCannotReachFinancialWrites() {
        when(repository.ownsAccount(1L, 7L)).thenReturn(true);
        for (LedgerErrorCode code : List.of(LedgerErrorCode.ACCOUNT_PASSWORD_REQUIRED,
                LedgerErrorCode.ACCOUNT_PASSWORD_MISMATCH, LedgerErrorCode.ACCOUNT_PASSWORD_LOCKED,
                LedgerErrorCode.ACCOUNT_AUTH_BUSY, LedgerErrorCode.ACCOUNT_AUTH_UNAVAILABLE)) {
            doThrow(new LedgerException(code)).when(authentication).verify(7L, 1L, "1234");
            assertCode(code, () -> service.create(7L, request("출금", "2")));
        }
        LedgerService unavailable = new LedgerService(repository, Optional.of(store), Optional.of(verifier), Optional.empty());
        assertCode(LedgerErrorCode.ACCOUNT_AUTH_UNAVAILABLE, () -> unavailable.create(7L, request("출금", "2")));
        verify(repository, never()).insert(any());
        verify(store, never()).insert(any());
        verify(repository, never()).findLatest(any());
    }

    @Test
    void missingStoreBlocksWritesAndRequestLookupBeforeAccessingTheRepository() {
        LedgerService disabled = new LedgerService(repository, Optional.empty(), Optional.empty(), Optional.empty());
        assertCode(LedgerErrorCode.LEDGER_NOT_READY, () -> disabled.create(7L, request("입금", "1")));
        assertCode(LedgerErrorCode.LEDGER_NOT_READY, () -> disabled.readRequest(7L, 1L, "RQ-1"));
        verifyNoInteractions(repository);
    }

    @Test
    void readsOwnedAccountWithoutRequestStore() {
        LedgerService readOnly = new LedgerService(repository, Optional.empty(), Optional.empty(), Optional.empty());
        when(repository.ownsAccount(1L, 7L)).thenReturn(true);
        LedgerEntry entry = entry("1000");
        when(repository.findLatest(1L)).thenReturn(entry);
        when(repository.findHistory(1L, null, 20)).thenReturn(List.of(entry));

        assertEquals(new BigDecimal("1000"), readOnly.readBalance(7L, 1L).getBalanceAfter());
        assertEquals(entry.getTxNo(), readOnly.readHistory(7L, 1L, null, 20).get(0).getTxNo());
        assertCode(LedgerErrorCode.NOT_FOUND, () -> readOnly.readBalance(8L, 1L));
        assertCode(LedgerErrorCode.NOT_FOUND, () -> readOnly.readHistory(8L, 1L, null, 20));
    }

    @Test
    void validatesAmountsAndOperationBeforeRepositoryAccess() {
        for (String amount : List.of("0", "-1", "1.01", "1000000000000000000")) {
            assertCode(LedgerErrorCode.INVALID_INPUT, () -> service.create(7L, request("출금", amount)));
        }
        assertCode(LedgerErrorCode.INVALID_INPUT, () -> service.create(7L, request("타행이체", "10")));
        assertCode(LedgerErrorCode.INVALID_INPUT, () -> service.create(7L, request("이체", "10")));
        LedgerTransferRequest missingReference = request("입금", "10");
        missingReference.setDepositReference(null);
        assertCode(LedgerErrorCode.INVALID_INPUT, () -> service.create(7L, missingReference));
        verifyNoInteractions(repository, store);
        // 승인 기록을 만드는 설정인지만 물어보고 , 승인 원본은 찾거나 만들지 않는다
        verify(verifier, never()).findApprovedChannel(any(), any(), any(), any());
        verify(verifier, never()).issueReference(any(), any(), any());
    }

    // 고객이 승인번호를 내지 않으면 비밀번호를 확인한 뒤 서버2 가 승인 기록을 만들고 , 그 번호를 원장 요청에 잇는다
    @Test
    void depositWithoutReferenceIsLinkedToTheServerIssuedApproval() {
        when(verifier.issuesReference()).thenReturn(true);
        when(verifier.issueReference(7L, 1L, new BigDecimal("500"))).thenReturn("srv-1");
        when(repository.ownsAccount(1L, 7L)).thenReturn(true);
        when(repository.findLatest(1L)).thenReturn(entry("1000"));
        LedgerTransferRequest deposit = request("입금", "500");
        deposit.setDepositReference(null);

        service.create(7L, deposit);
        ArgumentCaptor<LedgerRequestStore.Link> link = ArgumentCaptor.forClass(LedgerRequestStore.Link.class);
        verify(store).insert(link.capture());
        assertEquals("srv-1", link.getValue().getDepositReference());
        var order = inOrder(authentication, verifier, repository);
        order.verify(authentication).verify(7L, 1L, "1234");
        order.verify(verifier).issueReference(7L, 1L, new BigDecimal("500"));
        order.verify(repository).insert(any());
    }

    // 비밀번호가 틀리거나 남의 계좌면 승인 기록을 만들지 않는다
    @Test
    void approvalIsNotIssuedBeforeOwnershipAndPassword() {
        when(verifier.issuesReference()).thenReturn(true);
        LedgerTransferRequest deposit = request("입금", "500");
        deposit.setDepositReference(null);
        assertCode(LedgerErrorCode.NOT_FOUND, () -> service.create(8L, deposit));
        when(repository.ownsAccount(1L, 7L)).thenReturn(true);
        doThrow(new LedgerException(LedgerErrorCode.ACCOUNT_PASSWORD_MISMATCH)).when(authentication).verify(7L, 1L, "1234");
        assertCode(LedgerErrorCode.ACCOUNT_PASSWORD_MISMATCH, () -> service.create(7L, deposit));
        verify(verifier, never()).issueReference(any(), any(), any());
        verify(repository, never()).insert(any());
    }

    // 승인 기록을 만들지 못하면 입금하지 않는다
    @Test
    void depositStopsWhenNoApprovalWasIssued() {
        when(verifier.issuesReference()).thenReturn(true);
        when(repository.ownsAccount(1L, 7L)).thenReturn(true);
        LedgerTransferRequest deposit = request("입금", "500");
        deposit.setDepositReference(null);
        assertCode(LedgerErrorCode.DEPOSIT_NOT_APPROVED, () -> service.create(7L, deposit));
        when(verifier.issueReference(any(), any(), any())).thenReturn("not-server-issued");
        assertCode(LedgerErrorCode.DEPOSIT_NOT_APPROVED, () -> service.create(7L, deposit));
        verify(repository, never()).insert(any());
        verify(store, never()).insert(any());
    }

    @Test
    void transferStaysBlockedWithoutPairedRequestStorage() {
        LedgerTransferRequest request = request("이체", "100");
        request.setToAccountNo("110-2000");
        assertCode(LedgerErrorCode.LEDGER_NOT_READY, () -> service.create(7L, request));
        verifyNoInteractions(repository, verifier);
    }

    @Test
    void pairedTransferWritesOneDebitAndCreditAndReplayOnlyReads() {
        when(repository.ownsAccount(1L, 7L)).thenReturn(true);
        when(repository.findAccountIdByNumber("110-2000")).thenReturn(2L);
        when(repository.findAccountNumber(1L)).thenReturn("110-1000");
        when(repository.findLatest(1L)).thenReturn(entry("1000"));
        when(store.supportsPairedTransfers()).thenReturn(true);
        LedgerTransferRequest request = request("이체", "20");
        request.setToAccountNo("110-2000");

        LedgerEntryResponse first = service.create(7L, request);
        ArgumentCaptor<LedgerEntry> entries = ArgumentCaptor.forClass(LedgerEntry.class);
        ArgumentCaptor<LedgerRequestStore.Link> link = ArgumentCaptor.forClass(LedgerRequestStore.Link.class);
        verify(repository, times(2)).insert(entries.capture());
        verify(store).insert(link.capture());
        LedgerEntry debit = entries.getAllValues().get(0);
        LedgerEntry credit = entries.getAllValues().get(1);
        assertEquals("이체출금", debit.getEntryType());
        assertEquals("이체입금", credit.getEntryType());
        when(store.findByRequestNo(request.getRequestNo())).thenReturn(link.getValue());
        when(repository.findEntry(first.getTxNo(), 1L)).thenReturn(debit);
        when(repository.findEntry(first.getRecipientTxNo(), 2L)).thenReturn(credit);

        request.setAccountPassword(null);
        assertEquals(first.getTxNo(), service.create(7L, request).getTxNo());
        verify(repository, times(2)).insert(any());
        verify(store).insert(any());
        verify(authentication).verify(7L, 1L, "1234");
    }

    @Test
    void transferDoesNotAcceptFractionDepositApprovalReferenceOrBank() {
        LedgerTransferRequest fractional = request("이체", "10.01");
        fractional.setToAccountNo("110-2000");
        LedgerTransferRequest withApproval = request("이체", "10");
        withApproval.setToAccountNo("110-2000");
        withApproval.setDepositReference("APPROVAL-1");
        LedgerTransferRequest withBank = request("이체", "10");
        withBank.setToAccountNo("110-2000");
        withBank.setToBank("타행");
        assertCode(LedgerErrorCode.INVALID_INPUT, () -> service.create(7L, fractional));
        assertCode(LedgerErrorCode.INVALID_INPUT, () -> service.create(7L, withApproval));
        assertCode(LedgerErrorCode.INVALID_INPUT, () -> service.create(7L, withBank));
        verifyNoInteractions(repository, store, verifier);
    }

    @Test
    void depositsApprovedFundsAndPersistsTheLink() {
        when(repository.ownsAccount(1L, 7L)).thenReturn(true);
        when(repository.findLatest(1L)).thenReturn(entry("1000"));
        when(verifier.findApprovedChannel("APPROVAL-1", 7L, 1L, new BigDecimal("500"))).thenReturn("ATM");

        LedgerEntryResponse response = service.create(7L, request("입금", "500.00"));

        assertEquals(new BigDecimal("1500"), response.getBalanceAfter());
        assertEquals(new BigDecimal("500"), response.getAmount());
        assertNull(response.getChannel());
        assertTrue(response.getTxNo().startsWith("TX-"));
        assertEquals(30, response.getTxNo().length());
        ArgumentCaptor<LedgerRequestStore.Link> link = ArgumentCaptor.forClass(LedgerRequestStore.Link.class);
        verify(repository).insert(any(LedgerEntry.class));
        verify(store).insert(link.capture());
        assertEquals(response.getTxNo(), link.getValue().getTxNo());
        assertEquals("RQ-1", link.getValue().getRequestNo());
        assertEquals("APPROVAL-1", link.getValue().getDepositReference());
    }

    @Test
    void rejectsUnapprovedAndPreviouslyUsedDepositReferences() {
        when(repository.ownsAccount(1L, 7L)).thenReturn(true);
        LedgerTransferRequest request = request("입금", "500");
        assertCode(LedgerErrorCode.DEPOSIT_NOT_APPROVED, () -> service.create(7L, request));
        when(verifier.findApprovedChannel("APPROVAL-1", 7L, 1L, new BigDecimal("500"))).thenReturn("ATM");
        when(store.hasDepositReference("APPROVAL-1")).thenReturn(true);
        assertCode(LedgerErrorCode.REQUEST_CONFLICT, () -> service.create(7L, request));
        verify(repository, never()).insert(any());
    }

    @Test
    void refusesWithdrawalsForRestrictedAccountsOrInsufficientFunds() {
        when(repository.ownsAccount(1L, 7L)).thenReturn(true);
        when(repository.hasUnreleasedFreeze(1L)).thenReturn(true, false);
        when(repository.findLatest(1L)).thenReturn(entry("499"));
        LedgerTransferRequest request = request("출금", "500");
        assertCode(LedgerErrorCode.WITHDRAWAL_RESTRICTED, () -> service.create(7L, request));
        assertCode(LedgerErrorCode.INSUFFICIENT_FUNDS, () -> service.create(7L, request));
        verify(repository, never()).insert(any());
    }

    @Test
    void repeatsOriginalResultWithoutReapplyingWithdrawalAndRejectsChangedPayload() {
        LedgerEntry posted = new LedgerEntry("TX-1", 1L, "출금", new BigDecimal("500"),
                new BigDecimal("500"), null);
        when(repository.ownsAccount(1L, 7L)).thenReturn(true);
        when(store.findByRequestNo("RQ-1")).thenReturn(new LedgerRequestStore.Link("RQ-1", 7L, 1L, "TX-1", null));
        when(repository.findEntry("TX-1", 1L)).thenReturn(posted);

        LedgerTransferRequest withoutPassword = request("출금", "500");
        withoutPassword.setAccountPassword(null);
        assertEquals("TX-1", service.create(7L, withoutPassword).getTxNo());

        assertEquals("TX-1", service.create(7L, request("출금", "500.00")).getTxNo());
        assertEquals("TX-1", service.readRequest(7L, 1L, "RQ-1").getTxNo());
        assertCode(LedgerErrorCode.REQUEST_CONFLICT, () -> service.create(7L, request("출금", "501")));
        verify(repository, never()).insert(any());
        verify(repository, never()).findLatest(anyLong());
        verifyNoInteractions(verifier, authentication);
    }

    @Test
    void ownershipIsCheckedBeforeLookingUpHistoryOrRequests() {
        assertCode(LedgerErrorCode.NOT_FOUND, () -> service.readBalance(7L, 1L));
        assertCode(LedgerErrorCode.NOT_FOUND, () -> service.readHistory(7L, 1L, null, 20));
        assertCode(LedgerErrorCode.NOT_FOUND, () -> service.readRequest(7L, 1L, "RQ-1"));
        verify(repository, never()).findLatest(anyLong());
        verify(repository, never()).findHistory(any(), any(), anyInt());
        verifyNoInteractions(store);
    }

    @Test
    void ownedAccountWithoutEntriesReturnsZeroWithoutCreatingAnEntry() {
        when(repository.ownsAccount(1L, 7L)).thenReturn(true);

        LedgerEntryResponse balance = service.readBalance(7L, 1L);
        assertEquals(1L, balance.getAccountId());
        assertEquals(BigDecimal.ZERO, balance.getBalanceAfter());
        assertNull(balance.getEntryId());
        assertNull(balance.getTxNo());
        assertNull(balance.getOccurredAt());
        assertTrue(service.readHistory(7L, 1L, null, 20).isEmpty());
        assertCode(LedgerErrorCode.INSUFFICIENT_FUNDS, () -> service.create(7L, request("출금", "1")));
        verify(repository, never()).insert(any());
        verify(store, never()).insert(any());
    }

    @Test
    void ledgerQueryFailureIsNotAnOpeningBalance() {
        when(repository.ownsAccount(1L, 7L)).thenReturn(true);
        DataAccessResourceFailureException failure = new DataAccessResourceFailureException("test query failure");
        when(repository.findLatest(1L)).thenThrow(failure);

        assertSame(failure, assertThrows(DataAccessResourceFailureException.class, () -> service.readBalance(7L, 1L)));
        assertSame(failure, assertThrows(DataAccessResourceFailureException.class,
                () -> service.create(7L, request("출금", "1"))));
        verify(repository, never()).insert(any());
        verify(store, never()).insert(any());
    }

    @Test
    void balanceOverflowStillPreventsDeposit() {
        when(repository.ownsAccount(1L, 7L)).thenReturn(true);
        when(verifier.findApprovedChannel("APPROVAL-1", 7L, 1L, BigDecimal.ONE)).thenReturn("ATM");
        LedgerTransferRequest request = request("입금", "1");
        when(repository.findLatest(1L)).thenReturn(entry("999999999999999999"));
        assertCode(LedgerErrorCode.INVALID_BALANCE, () -> service.create(7L, request));
        verify(repository, never()).insert(any());
        verify(store, never()).insert(any());
    }

    private LedgerEntry entry(String balance) {
        return new LedgerEntry("TX-opening", 1L, "입금", new BigDecimal(balance), new BigDecimal(balance), null);
    }

    static LedgerTransferRequest request(String type, String amount) {
        LedgerTransferRequest request = new LedgerTransferRequest();
        request.setAccountPassword("1234");
        request.setRequestNo("RQ-1");
        request.setAccountId(1L);
        request.setRequestType(type);
        request.setAmount(new BigDecimal(amount));
        if ("입금".equals(type)) {
            request.setDepositReference("APPROVAL-1");
        }
        return request;
    }

    private void assertCode(LedgerErrorCode expected, Runnable action) {
        assertEquals(expected, assertThrows(LedgerException.class, action::run).getErrorCode());
    }
}
