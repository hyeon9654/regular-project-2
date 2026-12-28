package internal.ledger;

import internal.ledger.dto.LedgerEntryResponse;
import internal.ledger.dto.LedgerPosting;
import internal.ledger.dto.LedgerTransferRequest;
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
    public record RecipientLookup(String accountNo) {}

    @Transactional(readOnly=true)
    public internal.ledger.dto.LedgerRecipient recipient(String no) {
        if(no==null || no.length()>20 || !no.matches("[0-9]+(-[0-9]+)*"))
            throw new LedgerException(LedgerErrorCode.INVALID_INPUT);
        var rows=repository.recipientRows(no);
        if(rows.size()!=1) throw new LedgerException(LedgerErrorCode.NOT_FOUND);
        return maskedRecipient((Object[])rows.get(0));
    }

    @Transactional(readOnly=true)
    public List<internal.ledger.dto.LedgerRecipient> recentRecipients(Long member) {
        return repository.recentRecipientRows(member).stream().map(r->maskedRecipient((Object[])r)).toList();
    }

    private internal.ledger.dto.LedgerRecipient maskedRecipient(Object[] row) {
        String name=(String)row[1];
        int[] points=name.codePoints().toArray();
        String masked=points.length<2 ? "*" : new String(points,0,1)+
                (points.length==2 ? "*" : "*".repeat(points.length-2)+new String(points,points.length-1,1));
        return new internal.ledger.dto.LedgerRecipient((String)row[0],masked);
    }
    private static final String DEPOSIT = "입금";
    private static final String WITHDRAWAL = "출금";
    private static final String TRANSFER = "이체";
    private static final String TRANSFER_OUT = "이체출금";
    private static final String TRANSFER_IN = "이체입금";
    private static final BigDecimal MAX_AMOUNT = new BigDecimal("999999999999999999");

    private final LedgerRepository repository;
    private final Optional<LedgerRequestStore> requestStore;
    private final Optional<LedgerDepositVerifier> depositVerifier;
    private final Optional<LedgerAccountAuthentication> accountAuthentication;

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
        if (!DEPOSIT.equals(request.getRequestType())) repository.lockDebit(accountId);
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
                    && matchesReference(isDeposit, existingLink.getDepositReference(), request.getDepositReference())
                    && Objects.equals(existingLink.getRecipientAccountNo(), request.getToAccountNo());
            if (!matchesOriginalRequest) {
                throw new LedgerException(LedgerErrorCode.REQUEST_CONFLICT);
            }
            return linkedResponse(existingLink, existingEntry);
        }

        if (accountAuthentication.isEmpty()) {
            throw new LedgerException(LedgerErrorCode.ACCOUNT_AUTH_UNAVAILABLE);
        }
        accountAuthentication.get().verify(memberId, accountId, request.getAccountPassword());

        if (isTransfer) {
            return createPairedTransfer(store, memberId, request, requestedAmount);
        }

        String depositReference = null;
        if (isDeposit) {
            depositReference = verifyDeposit(store, memberId, request, requestedAmount);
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
                depositReference));
        return new LedgerEntryResponse(request.getRequestNo(), newEntry);
    }

    // Read only: lifecycle is supplied by the bank's registered state, not account existence.
    @Transactional(readOnly=true)
    public java.util.Map<String,Object> creditAccountState(long member,long account,internal.account.CreditAccountStateRepository states){
        var observed=java.time.Instant.now();requireOwnedAccount(member,account);internal.account.CreditAccountStateRepository.State state;
        try{state=states.read(member,account);}catch(IllegalArgumentException unavailable){throw new LedgerException(LedgerErrorCode.NOT_FOUND);}
        var answer=new java.util.LinkedHashMap<String,Object>();answer.put("accountId",account);answer.put("memberId",member);answer.put("lifecycle",state.lifecycle());answer.put("credentialVersion",state.credentialVersion());answer.put("version",state.version());answer.put("frozen",repository.hasUnreleasedFreeze(account));answer.put("observedAt",observed.toString());return answer;
    }

    // Only the dedicated signed-source/delegation boundary may call this inside its bank transaction.
    String postCreditFunding(UUID operation, CreditFundingApprovalRepository approvals) {
        var source=approvals.approval(operation);
        long account=((Number)source.get("account_id")).longValue();
        repository.lockDebit(account);
        var approved=approvals.lock(operation);
        long member=((Number)approved.get("member_id")).longValue();
        requireOwnedAccount(member,account);
        if(repository.hasUnreleasedFreeze(account))throw new LedgerException(LedgerErrorCode.WITHDRAWAL_RESTRICTED);
        String kind=(String)approved.get("kind");
        if(kind.equals("AUTO_INTEREST")){
            BigDecimal balance=requireUsableBalance(account),ceiling=approvals.autoCeiling(operation),cash=balance.min(ceiling);
            BigDecimal borrow=approvals.autoBorrow(operation).min(ceiling.subtract(cash)),paid=cash.add(borrow);
            if(balance.add(borrow).compareTo(MAX_AMOUNT)>0)throw new LedgerException(LedgerErrorCode.INVALID_BALANCE);
            String credit=null,debit=null;
            if(borrow.signum()>0)credit=appendCreditLeg(operation,member,account,true,borrow,balance.add(borrow));
            if(paid.signum()>0)debit=appendCreditLeg(operation,member,account,false,paid,balance.subtract(cash));
            approvals.finishAuto(operation,credit,debit,cash,borrow,paid,balance.subtract(cash));return debit;
        }
        if(!java.util.Set.of("DRAW","GENERAL_REPAY").contains(kind))throw new LedgerException(LedgerErrorCode.LEDGER_NOT_READY);
        BigDecimal amount=(BigDecimal)approved.get("amount"),balance=requireUsableBalance(account);
        BigDecimal after=kind.equals("DRAW")?balance.add(amount):balance.subtract(amount);
        if(after.signum()<0)throw new LedgerException(LedgerErrorCode.INSUFFICIENT_FUNDS);
        if(after.compareTo(MAX_AMOUNT)>0)throw new LedgerException(LedgerErrorCode.INVALID_BALANCE);
        String child;
        try{child=(kind.equals("DRAW")?"CI":"CD")+java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(operation.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8))).substring(0,28);}
        catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}
        var entry=new LedgerEntry(newTxNo(),account,kind.equals("DRAW")?DEPOSIT:WITHDRAWAL,amount,after,null);
        repository.insert(entry);
        requireRequestStore().insert(new LedgerRequestStore.Link(child,member,account,entry.getTxNo(),null));
        approvals.finish(operation,entry.getTxNo());
        return entry.getTxNo();
    }

    private String appendCreditLeg(UUID operation,long member,long account,boolean credit,BigDecimal amount,BigDecimal after){
        String child;
        try{child=(credit?"CI":"CD")+java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(operation.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8))).substring(0,28);}
        catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}
        var entry=new LedgerEntry(newTxNo(),account,credit?DEPOSIT:WITHDRAWAL,amount,after,null);repository.insert(entry);
        requireRequestStore().insert(new LedgerRequestStore.Link(child,member,account,entry.getTxNo(),null));return entry.getTxNo();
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

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public LedgerEntryResponse readBalance(Long memberId, Long accountId) {
        requireOwnedAccount(memberId, accountId);
        LedgerEntry entry = repository.findLatest(accountId);
        if (entry == null) {
            return new LedgerEntryResponse(accountId);
        }
        return new LedgerEntryResponse(null, entry);
    }

    @Transactional(readOnly = true)
    public List<LedgerEntryResponse> readHistory(Long memberId, Long accountId, Long beforeEntryId, int size) {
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

    // 요청 링크가 보이면 DB2 원장도 이미 함께 커밋된 상태다. 이 경로는 쓰기를 하지 않는다.
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public LedgerPosting readPosting(Long memberId, Long accountId, String requestNo) {
        LedgerRequestStore store = requireRequestStore();
        if (!validText(requestNo, 30)) {
            throw new LedgerException(LedgerErrorCode.INVALID_INPUT);
        }
        requireOwnedAccount(memberId, accountId);
        LedgerRequestStore.Link link = store.findByRequestNo(requestNo);
        LedgerEntry primary = findLinkedEntry(link, memberId, accountId);
        LedgerEntry incoming = linkedRecipient(link, primary);
        return new LedgerPosting(requestNo, link.getDepositReference(),
                new LedgerPosting.Entry(primary, repository.findAccountCopy(accountId)),
                incoming == null ? null : new LedgerPosting.Entry(incoming, repository.findAccountCopy(incoming.getAccountId())));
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
        LedgerEntry incoming = linkedRecipient(link, entry);
        return new LedgerEntryResponse(link.getRequestNo(), entry, incoming == null ? null : incoming.getTxNo());
    }

    private LedgerEntry linkedRecipient(LedgerRequestStore.Link link, LedgerEntry entry) {
        if (!TRANSFER_OUT.equals(entry.getEntryType())) {
            return null;
        }
        Long recipientAccountId = link.getRecipientAccountId();
        String recipientTxNo = link.getRecipientTxNo();
        if (recipientAccountId == null || recipientTxNo == null || link.getRecipientAccountNo() == null
                || entry.getAccountId().equals(recipientAccountId) || entry.getTxNo().equals(recipientTxNo)) {
            throw new LedgerException(LedgerErrorCode.LEDGER_NOT_READY);
        }
        // 요청 링크가 가리키는 입금 행의 짝을 확인한다.
        LedgerEntry incoming = repository.findEntry(recipientTxNo, recipientAccountId);
        if (incoming == null || !TRANSFER_IN.equals(incoming.getEntryType()) || entry.getAmount().signum() <= 0
                || incoming.getAmount().compareTo(entry.getAmount()) != 0
                || !link.getRecipientAccountNo().equals(entry.getCounterpartyAccountNo())
                || link.getSenderAccountNo() == null || !link.getSenderAccountNo().equals(incoming.getCounterpartyAccountNo())) {
            throw new LedgerException(LedgerErrorCode.LEDGER_NOT_READY);
        }
        return incoming;
    }

    // 같은 요청번호로 다시 온 입금인지 볼 때, 승인번호를 내지 않은 요청은 서버2가 만든 승인번호와만 짝이 된다.
    private boolean matchesReference(boolean isDeposit, String recorded, String requested) {
        if (isDeposit && requested == null) {
            return recorded != null && recorded.startsWith(LedgerDepositVerifier.SERVER_ISSUED);
        }
        return Objects.equals(recorded, requested);
    }

    // 입금 승인을 확인하고 원장에 연결할 승인번호를 돌려준다.
    private String verifyDeposit(LedgerRequestStore store, Long memberId, LedgerTransferRequest request,
                                 BigDecimal amount) {
        if (depositVerifier.isEmpty()) {
            throw new LedgerException(LedgerErrorCode.LEDGER_NOT_READY);
        }
        LedgerDepositVerifier verifier = depositVerifier.get();
        String reference = request.getDepositReference();
        if (reference == null) {
            // 고객이 승인번호를 내지 않은 교육용 입금: 이 트랜잭션에서 만든 승인 기록이 곧 승인 근거다.
            String issued = verifier.issueReference(memberId, request.getAccountId(), amount);
            if (!validText(issued, 100) || !issued.startsWith(LedgerDepositVerifier.SERVER_ISSUED)) {
                throw new LedgerException(LedgerErrorCode.DEPOSIT_NOT_APPROVED);
            }
            return issued;
        }
        String channel = verifier.findApprovedChannel(reference, memberId, request.getAccountId(), amount);
        if (!validText(channel, 20)) {
            throw new LedgerException(LedgerErrorCode.DEPOSIT_NOT_APPROVED);
        }
        if (store.hasDepositReference(reference)) {
            throw new LedgerException(LedgerErrorCode.REQUEST_CONFLICT);
        }
        return reference;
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

    private BigDecimal requireUsableBalance(Long accountId) {
        LedgerEntry entry = repository.findLatest(accountId);
        // 이미 존재를 확인한 계좌의 원장이 비어 있으면 0원에서 시작한다.
        if (entry == null) {
            return BigDecimal.ZERO;
        }
        BigDecimal balance = entry.getBalanceAfter();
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
            // 승인번호가 없는 입금은 서버2가 승인 기록을 만드는 설정에서만 받는다.
            boolean serverIssues = depositReference == null
                    && depositVerifier.map(LedgerDepositVerifier::issuesReference).orElse(false);
            if (!serverIssues && !validText(depositReference, 100)) {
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
