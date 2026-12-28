package external.transfer;

import external.common.exception.BusinessException;
import external.common.exception.CommonErrorCode;
import external.transfer.dto.TransferCreateRequest;
import external.transfer.dto.TransferCreateResponse;
import external.transfer.dto.TransferHistoryResponse;
import external.transfer.dto.TransferReadResponse;
import lombok.RequiredArgsConstructor;
import external.transfer.dto.LedgerResult;
import external.transfer.dto.BalanceCopyResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class TransferService {
    private final TransferRepository transferRepository;

    private final Optional<TransferExecution> execution;
    private final Optional<LedgerClient> ledgerClient;

    @Value("${fink.transfer.deposit.educational.enabled:false}")
    private boolean educationalDeposit;

    // 생성 경로는 회원 ID, 본문 존재 여부, 거래 유형별 규칙 순서로 검사한다.
    // 입력 오류는 각 오류 코드로 응답하고, 실행 어댑터가 등록된 환경에서만 원장에 전달한다.
    public TransferCreateResponse create(Long memberId, TransferCreateRequest request) {
        return validateCreate(memberId, request).submit(memberId, request);
    }

    public void preflight(Long memberId, TransferCreateRequest request) {
        TransferExecution writer = validateCreate(memberId, request);
        if (!TransferEntity.TRANSFER.equals(request.getRequestType()) || request.getAccountPassword() != null) {
            throw new BusinessException(CommonErrorCode.INVALID_INPUT);
        }
        writer.preflight(memberId, request);
    }

    private TransferExecution validateCreate(Long memberId, TransferCreateRequest request) {
        validateMemberId(memberId);
        if (request == null) {
            throw new BusinessException(CommonErrorCode.INVALID_INPUT);
        }
        TransferEntity.validateRequest(request.getRequestNo(), request.getAccountId(),
                request.getRequestType(), request.getAmount(), request.getToAccountNo());
        if (request.getToBank() != null) {
            throw new BusinessException(TransferErrorCode.INVALID_REQUEST_TYPE);
        }
        TransferExecution writer = requireExecution();
        String reference = request.getDepositReference();
        if (TransferEntity.DEPOSIT.equals(request.getRequestType())) {
            // 승인번호가 없는 입금은 교육용 입금 설정을 켠 서버에서만 원장으로 보낸다. 승인 기록은 서버2가 만든다.
            if (reference == null ? !educationalDeposit : reference.isBlank() || reference.length() > 100 || !reference.equals(reference.strip())) {
                throw new BusinessException(CommonErrorCode.INVALID_INPUT);
            }
        } else if (reference != null) {
            throw new BusinessException(CommonErrorCode.INVALID_INPUT);
        }
        return writer;
    }

    // 처리중 요청을 같은 요청번호로 이어 간다. 비밀번호가 없으면 은행 결과만 다시 확인한다.
    public TransferCreateResponse resume(Long memberId, String requestNo, String accountPassword) {
        validateRequestNo(memberId, requestNo);
        if (accountPassword != null && !accountPassword.matches("[0-9]{4}")) {
            throw new BusinessException(TransferErrorCode.ACCOUNT_PASSWORD_REQUIRED);
        }
        return requireExecution().resume(memberId, requestNo, accountPassword);
    }

    // 은행에 보내기 전인 본인 요청만 취소한다. 이미 끝난 요청이면 저장된 결과를 그대로 돌려준다.
    public TransferReadResponse cancel(Long memberId, String requestNo) {
        validateRequestNo(memberId, requestNo);
        TransferExecution writer = requireExecution();
        requireRequestOwnershipSource();
        TransferEntity entity = transferRepository.findOwnedRequest(requestNo, memberId);
        if (entity == null) throw new BusinessException(TransferErrorCode.RESOURCE_NOT_FOUND);
        if (!"처리중".equals(entity.getStatus())) return new TransferReadResponse(entity, null);
        writer.cancel(requestNo);
        return new TransferReadResponse(transferRepository.findOwnedRequest(requestNo, memberId), null);
    }

    private void validateRequestNo(Long memberId, String requestNo) {
        validateMemberId(memberId);
        if (requestNo == null || requestNo.isBlank() || requestNo.length() > 30) {
            throw new BusinessException(TransferErrorCode.INVALID_REQUEST_NO);
        }
    }

    private TransferExecution requireExecution() {
        return execution.orElseThrow(() -> new BusinessException(ledgerClient.isPresent()
                ? TransferErrorCode.TRANSFER_STORE_NOT_READY : TransferErrorCode.CORE_NOT_CONNECTED));
    }

    // 읽기 전용 트랜잭션에서 요청번호와 회원 ID를 함께 전달해 조회 범위를 정한다.
    @Transactional(readOnly = true)
    public TransferReadResponse read(Long memberId, String requestNo) {
        validateRequestNo(memberId, requestNo);
        requireRequestOwnershipSource();
        TransferEntity entity = transferRepository.findOwnedRequest(requestNo, memberId);
        // 요청이 없거나 조회 조건에 맞는 본인 요청이 없으면 동일하게 404를 반환한다.
        if (entity == null) {
            throw new BusinessException(TransferErrorCode.RESOURCE_NOT_FOUND);
        }
        String next = "처리중".equals(entity.getStatus())
                ? execution.map(writer -> writer.nextAction(memberId, requestNo)).orElse(null) : null;
        return new TransferReadResponse(entity, next);
    }

    // 계좌 ID와 페이지 범위를 먼저 검사하고, 계좌 소유 확인을 통과하면 요청 목록을 읽는다.
    @Transactional(readOnly = true)
    public List<TransferReadResponse> readList(Long memberId, Long accountId, int page, int size) {
        validateMemberId(memberId);
        if (accountId == null || accountId <= 0) {
            throw new BusinessException(TransferErrorCode.INVALID_ACCOUNT_ID);
        }
        if (page < 0 || size < 1 || size > 100) {
            throw new BusinessException(TransferErrorCode.INVALID_PAGE);
        }
        requireRequestOwnershipSource();
        if (transferRepository.countOwnedAccount(accountId, memberId) == 0) {
            throw new BusinessException(TransferErrorCode.RESOURCE_NOT_FOUND);
        }
        // 페이지 번호는 0부터 시작한다. page=1, size=20이면 앞의 20건을 건너뛴다.
        // 곱하기 전에 page를 long으로 바꿔 큰 페이지 번호에서 int 범위를 넘는 계산을 처리한다.
        long offset = (long) page * size;
        List<TransferEntity> entities = transferRepository.findOwnedRequests(accountId, memberId, size, offset);
        // Repository가 가져온 순서대로 각 행을 응답 DTO로 바꾼다. 결과가 없으면 빈 목록을 반환한다.
        List<TransferReadResponse> responses = new ArrayList<>();
        for (TransferEntity entity : entities) {
            responses.add(new TransferReadResponse(entity));
        }
        return responses;
    }

    public LedgerResult balance(Long member, Long accountId) {
        return ledgerForCustomer(member, accountId).balance(member, accountId);
    }

    @Transactional(readOnly = true)
    public BalanceCopyResponse balanceCopy(Long memberId, Long accountId) {
        validateHistoryAccount(memberId, accountId);
        requireRequestOwnershipSource();
        TransferRepository.BalanceCopyRow row = transferRepository.findOwnedBalanceCopy(accountId, memberId);
        // DB1에 없는 계좌와 타인 계좌는 같은 응답으로 존재 여부를 숨긴다.
        if (row == null) throw new BusinessException(TransferErrorCode.RESOURCE_NOT_FOUND);
        if (row.getEntryId() == null) throw new BusinessException(TransferErrorCode.LEDGER_COPY_NOT_FOUND);
        return new BalanceCopyResponse(row.getAccountId(), row.getEntryId(), row.getBalanceAfter(),
                row.getTxNo(), row.getOccurredAt(), row.getCopiedAt(), "DB1_COPY");
    }

    public List<LedgerResult> history(Long member, Long accountId, Long before, int size) {
        if ((before != null && before <= 0) || size < 1 || size > 100) {
            throw new BusinessException(TransferErrorCode.INVALID_PAGE);
        }
        return ledgerForCustomer(member, accountId).history(member, accountId, before, size);
    }

    // 소유권 확인과 목록을 DB1의 같은 읽기 스냅샷에서 확인한다.
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<TransferHistoryResponse> readHistory(Long memberId, Long accountId, String type, int page, int size) {
        validateHistoryAccount(memberId, accountId);
        if (page < 0 || size < 1 || size > 100) {
            throw new BusinessException(TransferErrorCode.INVALID_PAGE);
        }
        if (type == null || !List.of("전체", "입금", "출금", "이체입금", "이체출금").contains(type)) {
            throw new BusinessException(TransferErrorCode.INVALID_HISTORY_TYPE);
        }
        requireRequestOwnershipSource();
        if (transferRepository.countOwnedAccount(accountId, memberId) == 0) {
            throw new BusinessException(TransferErrorCode.RESOURCE_NOT_FOUND);
        }
        List<TransferHistoryResponse> result = new ArrayList<>();
        for (TransferRepository.HistoryRow row : transferRepository.findHistory(accountId, memberId, type, size,
                (long) page * size)) {
            result.add(toHistoryResponse(row));
        }
        return result;
    }

    @Transactional(readOnly = true)
    public TransferHistoryResponse readHistoryEntry(Long memberId, Long accountId, String txNo) {
        validateHistoryAccount(memberId, accountId);
        if (txNo == null || txNo.isBlank() || txNo.length() > 30) {
            throw new BusinessException(TransferErrorCode.INVALID_TRANSACTION_NO);
        }
        requireRequestOwnershipSource();
        TransferRepository.HistoryRow row = transferRepository.findHistoryEntry(accountId, memberId, txNo);
        if (row == null) {
            throw new BusinessException(TransferErrorCode.RESOURCE_NOT_FOUND);
        }
        return toHistoryResponse(row);
    }

    private void validateHistoryAccount(Long memberId, Long accountId) {
        validateMemberId(memberId);
        if (accountId == null || accountId <= 0) {
            throw new BusinessException(TransferErrorCode.INVALID_ACCOUNT_ID);
        }
    }

    private TransferHistoryResponse toHistoryResponse(TransferRepository.HistoryRow row) {
        String type = row.getType();
        String accountNo = row.getAccountNo();
        String otherNo = row.getOtherNo();
        String memo = row.getMemo();
        boolean outgoing = "출금".equals(type) || "이체출금".equals(type);
        String name = memo == null || memo.isBlank() ? type : memo;
        // 원장·요청에는 양수를 저장한다. 응답의 금액 방향과 송수신 계좌만 바꾼다.
        return new TransferHistoryResponse(row.getEntryId(), row.getRequestId(), accountNo, type, name, otherNo,
                outgoing ? accountNo : otherNo, outgoing ? otherNo : accountNo,
                outgoing ? row.getAmount().negate() : row.getAmount(), row.getBalanceAfter(), row.getStatus(),
                row.getTxNo(), row.getRequestNo(), row.getAt(), row.getProcessedAt(), null);
    }

    // 잔액과 거래내역의 소유권은 서버2가 DB2.account에서 확인한다. DB1 사본 지연에 의존하지 않는다.
    private LedgerClient ledgerForCustomer(Long member, Long accountId) {
        validateMemberId(member);
        if (accountId == null || accountId <= 0) throw new BusinessException(TransferErrorCode.INVALID_ACCOUNT_ID);
        return ledgerClient.orElseThrow(() -> new BusinessException(TransferErrorCode.CORE_NOT_CONNECTED));
    }

    // DB1 요청 이력에는 회원 번호가 없다. 소유 관계를 읽을 수 없는 환경에서는 이력을 공개하지 않는다.
    private void requireRequestOwnershipSource() {
        if (transferRepository.missingAccountProjection()) {
            throw new BusinessException(TransferErrorCode.TRANSFER_STORE_NOT_READY);
        }
    }

    // Controller를 거치지 않고 Service를 호출하는 경우에도 회원 ID 조건을 확인한다.
    private void validateMemberId(Long memberId) {
        if (memberId == null || memberId <= 0) {
            throw new BusinessException(CommonErrorCode.UNAUTHORIZED);
        }
    }
}
