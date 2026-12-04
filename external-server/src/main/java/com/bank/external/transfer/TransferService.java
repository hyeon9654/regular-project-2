package com.bank.external.transfer;

import com.bank.external.common.exception.BusinessException;
import com.bank.external.common.exception.CommonErrorCode;
import com.bank.external.transfer.dto.TransferCreateRequest;
import com.bank.external.transfer.dto.TransferCreateResponse;
import com.bank.external.transfer.dto.TransferReadResponse;
import lombok.RequiredArgsConstructor;
import com.bank.external.transfer.dto.LedgerResult;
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

    // 생성 경로는 회원 ID, 본문 존재 여부, 거래 유형별 규칙 순서로 검사한다.
    // 입력 오류는 각 오류 코드로 응답하고, 실행 어댑터가 등록된 환경에서만 원장에 전달한다.
    public TransferCreateResponse create(Long memberId, TransferCreateRequest request) {
        validateMemberId(memberId);
        if (request == null) {
            throw new BusinessException(CommonErrorCode.INVALID_INPUT);
        }
        TransferEntity.validateRequest(request.getRequestNo(), request.getAccountId(),
                request.getRequestType(), request.getAmount(), request.getToAccountNo());
        if (request.getToBank() != null) {
            throw new BusinessException(TransferErrorCode.INVALID_REQUEST_TYPE);
        }
        if (execution.isEmpty()) {
            throw new BusinessException(ledgerClient.isPresent()
                    ? TransferErrorCode.TRANSFER_STORE_NOT_READY : TransferErrorCode.CORE_NOT_CONNECTED);
        }
        String reference = request.getDepositReference();
        if (TransferEntity.DEPOSIT.equals(request.getRequestType())) {
            if (reference == null || reference.isBlank() || reference.length() > 100 || !reference.equals(reference.strip())) {
                throw new BusinessException(CommonErrorCode.INVALID_INPUT);
            }
        } else if (reference != null) {
            throw new BusinessException(CommonErrorCode.INVALID_INPUT);
        }
        return execution.get().submit(memberId, request);
    }

    // 읽기 전용 트랜잭션에서 요청번호와 회원 ID를 함께 전달해 조회 범위를 정한다.
    @Transactional(readOnly = true)
    public TransferReadResponse read(Long memberId, String requestNo) {
        validateMemberId(memberId);
        if (requestNo == null || requestNo.isBlank() || requestNo.length() > 30) {
            throw new BusinessException(TransferErrorCode.INVALID_REQUEST_NO);
        }
        requireRequestOwnershipSource();
        TransferEntity entity = transferRepository.findOwnedRequest(requestNo, memberId);
        // 요청이 없거나 조회 조건에 맞는 본인 요청이 없으면 동일하게 404를 반환한다.
        if (entity == null) {
            throw new BusinessException(TransferErrorCode.RESOURCE_NOT_FOUND);
        }
        return new TransferReadResponse(entity);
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

    public List<LedgerResult> history(Long member, Long accountId, Long before, int size) {
        if ((before != null && before <= 0) || size < 1 || size > 100) {
            throw new BusinessException(TransferErrorCode.INVALID_PAGE);
        }
        return ledgerForCustomer(member, accountId).history(member, accountId, before, size);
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
