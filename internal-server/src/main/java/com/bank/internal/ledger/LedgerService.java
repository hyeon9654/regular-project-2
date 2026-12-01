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
    private static final BigDecimal MAX_AMOUNT = new BigDecimal("999999999999999999");

    private final LedgerRepository repository;
    private final Optional<LedgerRequestStore> requestStore;
    private final Optional<LedgerDepositVerifier> depositVerifier;

    // 잔액 조회부터 원장·요청 링크 INSERT까지 하나의 독립 트랜잭션으로 처리한다.
    @Transactional(isolation = Isolation.SERIALIZABLE, propagation = Propagation.REQUIRES_NEW)
    public LedgerEntryResponse create(Long memberId, LedgerTransferRequest request) {
        LedgerRequestStore store = requireRequestStore();
        validateTransfer(request);
        Long accountId = request.getAccountId();
        requireOwnedAccount(memberId, accountId);
        BigDecimal requestedAmount = request.getAmount().setScale(0);
        boolean isDeposit = DEPOSIT.equals(request.getRequestType());
        BigDecimal signedAmount = requestedAmount;
        // 요청 금액은 양수로 받고, 원장에 출금을 기록할 때 음수로 바꾼다.
        if (!isDeposit) {
            signedAmount = requestedAmount.negate();
        }

        // 원장 결과가 존재하는 동일 요청은 잔액이나 승인 상태를 다시 판단하지 않는다.
        LedgerRequestStore.Link existingLink = store.findByRequestNo(request.getRequestNo());
        if (existingLink != null) {
            LedgerEntry existingEntry = findLinkedEntry(existingLink, memberId, accountId);
            boolean matchesOriginalRequest = existingEntry.getEntryType().equals(request.getRequestType())
                    && existingEntry.getAmount().compareTo(signedAmount) == 0
                    && Objects.equals(existingLink.getDepositReference(), request.getDepositReference());
            if (!matchesOriginalRequest) {
                throw new LedgerException(LedgerErrorCode.REQUEST_CONFLICT);
            }
            return new LedgerEntryResponse(existingLink.getRequestNo(), existingEntry);
        }

        String channel = "회원 앱";
        if (isDeposit) {
            channel = approvedDepositChannel(store, memberId, request, requestedAmount);
        } else if (repository.isWithdrawalRestricted(accountId)) {
            throw new LedgerException(LedgerErrorCode.WITHDRAWAL_RESTRICTED);
        }

        BigDecimal currentBalance = requireLatest(accountId).getBalanceAfter();
        if (currentBalance == null || currentBalance.signum() < 0 || currentBalance.compareTo(MAX_AMOUNT) > 0) {
            throw new LedgerException(LedgerErrorCode.LEDGER_NOT_READY);
        }
        BigDecimal nextBalance = currentBalance.add(signedAmount);
        if (nextBalance.signum() < 0) {
            throw new LedgerException(LedgerErrorCode.INSUFFICIENT_FUNDS);
        }
        if (nextBalance.compareTo(MAX_AMOUNT) > 0) {
            throw new LedgerException(LedgerErrorCode.INVALID_BALANCE);
        }

        String txNo = "TX-" + UUID.randomUUID().toString().replace("-", "").substring(0, 27);
        LedgerEntry newEntry = new LedgerEntry(txNo, accountId, request.getRequestType(), signedAmount, nextBalance,
                channel);
        repository.insert(newEntry);
        store.insert(new LedgerRequestStore.Link(request.getRequestNo(), memberId, accountId, txNo,
                request.getDepositReference()));
        return new LedgerEntryResponse(request.getRequestNo(), newEntry);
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
        return new LedgerEntryResponse(requestNo, findLinkedEntry(existingLink, memberId, accountId));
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

    private String approvedDepositChannel(LedgerRequestStore store, Long memberId, LedgerTransferRequest request,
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
        return channel;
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
        if (!isDeposit && !WITHDRAWAL.equals(requestType)) {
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
    }

    private boolean validText(String text, int maxLength) {
        return text != null && !text.isBlank() && text.length() <= maxLength && text.equals(text.strip());
    }
}
