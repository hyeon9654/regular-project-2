package com.bank.internal.ledger;

import com.bank.internal.ledger.dto.LedgerEntryResponse;
import com.bank.internal.ledger.dto.LedgerTransferRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class LedgerService {
    private static final String DEPOSIT = "입금";
    private static final String WITHDRAWAL = "출금";
    private static final String TRANSFER = "이체";
    private static final String TRANSFER_OUT = "이체출금";
    private static final String TRANSFER_IN = "이체입금";
    private static final BigDecimal MAX_AMOUNT = new BigDecimal("999999999999999999");

    private final LedgerRepository repository;
    private final Optional<LedgerRequestStore> requestStore;
    private final Optional<LedgerDepositVerifier> depositVerifier;

    // 잔액 조회부터 원장·요청 링크 INSERT까지 하나의 독립 트랜잭션으로 처리한다.
    @Transactional(isolation = Isolation.SERIALIZABLE, propagation = Propagation.REQUIRES_NEW)
    public LedgerEntryResponse create(Long memberId, LedgerTransferRequest request) {
        LedgerRequestStore store = requireRequestStore();
        validateTransfer(request);
        boolean isTransfer = TRANSFER.equals(request.getRequestType());
        if (isTransfer && !store.supportsPairedTransfers()) {
            throw new LedgerException(LedgerErrorCode.LEDGER_NOT_READY);
        }
        Long accountId = request.getAccountId();
        requireOwnedAccount(memberId, accountId);
        BigDecimal requestedAmount = request.getAmount().setScale(0);
        boolean isDeposit = DEPOSIT.equals(request.getRequestType());
        String entryType = request.getRequestType();
        if (isTransfer) {
            entryType = TRANSFER_OUT;
        }

        // 원장 결과가 존재하는 동일 요청은 잔액이나 승인 상태를 다시 판단하지 않는다.
        LedgerRequestStore.Link existingLink = store.findByRequestNo(request.getRequestNo());
        if (existingLink != null) {
            LedgerEntry existingEntry = findLinkedEntry(existingLink, memberId, accountId);
            boolean matchesOriginalRequest = existingEntry.getEntryType().equals(entryType)
                    && existingEntry.getAmount().compareTo(requestedAmount) == 0
                    && Objects.equals(existingLink.getDepositReference(), request.getDepositReference())
                    && Objects.equals(existingLink.getRecipientAccountNo(), request.getToAccountNo());
            if (!matchesOriginalRequest) {
                throw new LedgerException(LedgerErrorCode.REQUEST_CONFLICT);
            }
            return linkedResponse(existingLink, existingEntry);
        }

        if (isTransfer) {
            return createPairedTransfer(store, memberId, request, requestedAmount);
        }

        if (isDeposit) {
            verifyDeposit(store, memberId, request, requestedAmount);
        } else if (repository.hasUnreleasedFreeze(accountId)) {
            throw new LedgerException(LedgerErrorCode.WITHDRAWAL_RESTRICTED);
        }

        // DB2의 마지막 원장 행에서 시작한다. 과거 행의 잔액 대신 다음 행에 쓸 잔액을 계산한다.
        BigDecimal currentBalance = requireUsableBalance(accountId);
        BigDecimal nextBalance;
        if (isDeposit) {
            nextBalance = currentBalance.add(requestedAmount);
        } else {
            nextBalance = currentBalance.subtract(requestedAmount);
        }
        if (nextBalance.signum() < 0) {
            throw new LedgerException(LedgerErrorCode.INSUFFICIENT_FUNDS);
        }
        if (nextBalance.compareTo(MAX_AMOUNT) > 0) {
            throw new LedgerException(LedgerErrorCode.INVALID_BALANCE);
        }

        String txNo = newTxNo();
        LedgerEntry newEntry = new LedgerEntry(txNo, accountId, entryType, requestedAmount, nextBalance, null);
        repository.insert(newEntry);
        store.insert(new LedgerRequestStore.Link(request.getRequestNo(), memberId, accountId, txNo,
                request.getDepositReference()));
        return new LedgerEntryResponse(request.getRequestNo(), newEntry);
    }

    private LedgerEntryResponse createPairedTransfer(LedgerRequestStore store, Long memberId,
                                                      LedgerTransferRequest request, BigDecimal amount) {
        Long senderAccountId = request.getAccountId();
        Long recipientAccountId = repository.findAccountIdByNumber(request.getToAccountNo());
        if (recipientAccountId == null) {
            throw new LedgerException(LedgerErrorCode.NOT_FOUND);
        }
        if (senderAccountId.equals(recipientAccountId)) {
            throw new LedgerException(LedgerErrorCode.INVALID_INPUT);
        }
        if (repository.hasUnreleasedFreeze(senderAccountId)) {
            throw new LedgerException(LedgerErrorCode.TRANSFER_RESTRICTED);
        }

        BigDecimal senderBalance = requireUsableBalance(senderAccountId).subtract(amount);
        if (senderBalance.signum() < 0) {
            throw new LedgerException(LedgerErrorCode.INSUFFICIENT_FUNDS);
        }
        BigDecimal recipientBalance = requireUsableBalance(recipientAccountId).add(amount);
        if (recipientBalance.compareTo(MAX_AMOUNT) > 0) {
            throw new LedgerException(LedgerErrorCode.INVALID_BALANCE);
        }

        // create()의 트랜잭션 안에서 양쪽 원장과 연결을 모두 추가한다.
        String senderNumber = repository.findAccountNumber(senderAccountId);
        LedgerEntry outgoing = new LedgerEntry(newTxNo(), senderAccountId, TRANSFER_OUT, amount,
                senderBalance, request.getToAccountNo());
        LedgerEntry incoming = new LedgerEntry(newTxNo(), recipientAccountId, TRANSFER_IN, amount,
                recipientBalance, senderNumber);
        repository.insert(outgoing);
        repository.insert(incoming);
        store.insert(new LedgerRequestStore.Link(request.getRequestNo(), memberId, senderAccountId,
                outgoing.getTxNo(), null, recipientAccountId, request.getToAccountNo(), incoming.getTxNo(), senderNumber));
        return new LedgerEntryResponse(request.getRequestNo(), outgoing, incoming.getTxNo());
    }

    @Transactional(readOnly = true)
    public LedgerEntryResponse readBalance(Long memberId, Long accountId) {
        requireRequestStore();
        requireOwnedAccount(memberId, accountId);
        return new LedgerEntryResponse(null, requireLatest(accountId));
    }

    @Transactional(readOnly = true)
    public List<LedgerEntryResponse> readHistory(Long memberId, Long accountId, Long beforeEntryId, int size) {
        requireRequestStore();
        if ((beforeEntryId != null && beforeEntryId <= 0) || size < 1 || size > 100) {
            throw new LedgerException(LedgerErrorCode.INVALID_INPUT);
        }
        requireOwnedAccount(memberId, accountId);
        List<LedgerEntryResponse> responses = new ArrayList<>();
        for (LedgerEntry entry : repository.findHistory(accountId, beforeEntryId, size)) {
            responses.add(new LedgerEntryResponse(null, entry));
        }
        return responses;
    }

    @Transactional(readOnly = true)
    public LedgerEntryResponse readRequest(Long memberId, Long accountId, String requestNo) {
        LedgerRequestStore store = requireRequestStore();
        if (!validText(requestNo, 30)) {
            throw new LedgerException(LedgerErrorCode.INVALID_INPUT);
        }
        requireOwnedAccount(memberId, accountId);
        LedgerRequestStore.Link existingLink = store.findByRequestNo(requestNo);
        LedgerEntry entry = findLinkedEntry(existingLink, memberId, accountId);
        return linkedResponse(existingLink, entry);
    }

    private LedgerEntry findLinkedEntry(LedgerRequestStore.Link existingLink, Long memberId, Long accountId) {
        if (existingLink == null || !memberId.equals(existingLink.getMemberId())
                || !accountId.equals(existingLink.getAccountId())) {
            throw new LedgerException(LedgerErrorCode.NOT_FOUND);
        }
        LedgerEntry entry = repository.findEntry(existingLink.getTxNo(), accountId);
        if (entry == null) {
            throw new LedgerException(LedgerErrorCode.LEDGER_NOT_READY);
        }
        return entry;
    }

    private LedgerEntryResponse linkedResponse(LedgerRequestStore.Link link, LedgerEntry entry) {
        if (!TRANSFER_OUT.equals(entry.getEntryType())) {
            return new LedgerEntryResponse(link.getRequestNo(), entry);
        }
        Long recipientAccountId = link.getRecipientAccountId();
        String recipientTxNo = link.getRecipientTxNo();
        if (recipientAccountId == null || recipientTxNo == null || link.getRecipientAccountNo() == null
                || entry.getAccountId().equals(recipientAccountId) || entry.getTxNo().equals(recipientTxNo)) {
            throw new LedgerException(LedgerErrorCode.LEDGER_NOT_READY);
        }
        // 응답 전에 연결된 입금 행을 확인한다. 상대 계좌 잔액은 응답에 포함하지 않는다.
        LedgerEntry incoming = repository.findEntry(recipientTxNo, recipientAccountId);
        if (incoming == null || !TRANSFER_IN.equals(incoming.getEntryType()) || entry.getAmount().signum() <= 0
                || incoming.getAmount().compareTo(entry.getAmount()) != 0
                || !link.getRecipientAccountNo().equals(entry.getCounterpartyAccountNo())
                || link.getSenderAccountNo() == null || !link.getSenderAccountNo().equals(incoming.getCounterpartyAccountNo())) {
            throw new LedgerException(LedgerErrorCode.LEDGER_NOT_READY);
        }
        return new LedgerEntryResponse(link.getRequestNo(), entry, recipientTxNo);
    }

    private void verifyDeposit(LedgerRequestStore store, Long memberId, LedgerTransferRequest request,
                               BigDecimal amount) {
        if (depositVerifier.isEmpty()) {
            throw new LedgerException(LedgerErrorCode.LEDGER_NOT_READY);
        }
        LedgerDepositVerifier verifier = depositVerifier.get();
        String reference = request.getDepositReference();
        String channel = verifier.findApprovedChannel(reference, memberId, request.getAccountId(), amount);
        if (!validText(channel, 20)) {
            throw new LedgerException(LedgerErrorCode.DEPOSIT_NOT_APPROVED);
        }
        if (store.hasDepositReference(reference)) {
            throw new LedgerException(LedgerErrorCode.REQUEST_CONFLICT);
        }
    }

    private void requireOwnedAccount(Long memberId, Long accountId) {
        if (memberId == null || memberId <= 0) {
            throw new LedgerException(LedgerErrorCode.UNTRUSTED_CALLER);
        }
        if (accountId == null || accountId <= 0) {
            throw new LedgerException(LedgerErrorCode.INVALID_INPUT);
        }
        if (!repository.ownsAccount(accountId, memberId)) {
            throw new LedgerException(LedgerErrorCode.NOT_FOUND);
        }
    }

    private LedgerEntry requireLatest(Long accountId) {
        LedgerEntry entry = repository.findLatest(accountId);
        if (entry == null) {
            // 계좌 개설 잔액에 대한 명세가 없으므로 빈 원장을 0원으로 간주하지 않는다.
            throw new LedgerException(LedgerErrorCode.LEDGER_NOT_READY);
        }
        return entry;
    }

    private BigDecimal requireUsableBalance(Long accountId) {
        BigDecimal balance = requireLatest(accountId).getBalanceAfter();
        if (balance == null || balance.signum() < 0 || balance.compareTo(MAX_AMOUNT) > 0) {
            throw new LedgerException(LedgerErrorCode.LEDGER_NOT_READY);
        }
        return balance;
    }

    private String newTxNo() {
        return "TX-" + UUID.randomUUID().toString().replace("-", "").substring(0, 27);
    }

    private LedgerRequestStore requireRequestStore() {
        // 운영 링크 저장소가 등록되어 있어야 원장 기능을 진행할 수 있다.
        if (requestStore.isEmpty()) {
            throw new LedgerException(LedgerErrorCode.LEDGER_NOT_READY);
        }
        return requestStore.get();
    }

    private void validateTransfer(LedgerTransferRequest request) {
        if (request == null || !validText(request.getRequestNo(), 30)) {
            throw new LedgerException(LedgerErrorCode.INVALID_INPUT);
        }
        String requestType = request.getRequestType();
        boolean isDeposit = DEPOSIT.equals(requestType);
        boolean isTransfer = TRANSFER.equals(requestType);
        if (!isDeposit && !WITHDRAWAL.equals(requestType) && !isTransfer) {
            throw new LedgerException(LedgerErrorCode.INVALID_INPUT);
        }

        BigDecimal amount = request.getAmount();
        if (amount == null || amount.compareTo(BigDecimal.ONE) < 0 || amount.compareTo(MAX_AMOUNT) > 0) {
            throw new LedgerException(LedgerErrorCode.INVALID_INPUT);
        }
        // 뒤쪽 0을 지우면 10.00은 정수이고, 10.01은 소수 자리가 남는다.
        if (amount.stripTrailingZeros().scale() > 0) {
            throw new LedgerException(LedgerErrorCode.INVALID_INPUT);
        }

        String depositReference = request.getDepositReference();
        if (isDeposit) {
            if (!validText(depositReference, 100)) {
                throw new LedgerException(LedgerErrorCode.INVALID_INPUT);
            }
        } else if (depositReference != null) {
            throw new LedgerException(LedgerErrorCode.INVALID_INPUT);
        }

        String toAccountNo = request.getToAccountNo();
        if (isTransfer) {
            // 은행이 지정된 요청을 Fink 계좌 이체로 실행하지 않는다.
            if (request.getToBank() != null) {
                throw new LedgerException(LedgerErrorCode.INVALID_INPUT);
            }
            if (toAccountNo == null || toAccountNo.length() > 20 || !toAccountNo.matches("[0-9]+(-[0-9]+)*")) {
                throw new LedgerException(LedgerErrorCode.INVALID_INPUT);
            }
        } else if (toAccountNo != null || request.getToBank() != null) {
            throw new LedgerException(LedgerErrorCode.INVALID_INPUT);
        }
    }

    private boolean validText(String text, int maxLength) {
        return text != null && !text.isBlank() && text.length() <= maxLength && text.equals(text.strip());
    }
}
