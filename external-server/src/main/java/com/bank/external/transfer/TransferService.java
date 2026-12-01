package com.bank.external.transfer;

import com.bank.external.common.exception.BusinessException;
import com.bank.external.common.exception.CommonErrorCode;
import com.bank.external.transfer.dto.TransferCreateRequest;
import com.bank.external.transfer.dto.TransferCreateResponse;
import com.bank.external.transfer.dto.TransferReadResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

@Service
@RequiredArgsConstructor
public class TransferService {
    private final TransferRepository transferRepository;

    public TransferCreateResponse create(Long memberId, TransferCreateRequest request) {
        validateMemberId(memberId);
        if (request == null) {
            throw new BusinessException(CommonErrorCode.INVALID_INPUT);
        }
        TransferEntity.validateRequest(request.getRequestNo(), request.getAccountId(),
                request.getRequestType(), request.getAmount());
        // 사용자 결정: 서버2 연동 전에는 503. DB 조회/저장, HTTP 호출, 원장 실행 모두 하지 않는다.
        // 계좌 권한 확인, 서버2 멱등성, 요청번호 UNIQUE 충돌 처리가 갖춰진 뒤에만 접수를 연결한다.
        throw new BusinessException(TransferErrorCode.CORE_NOT_CONNECTED);
    }

    @Transactional(readOnly = true)
    public TransferReadResponse read(Long memberId, String requestNo) {
        validateMemberId(memberId);
        if (requestNo == null || requestNo.isBlank() || requestNo.length() > 30) {
            throw new BusinessException(TransferErrorCode.INVALID_REQUEST_NO);
        }
        TransferEntity entity = transferRepository.findOwnedRequest(requestNo, memberId);
        if (entity == null) {
            throw new BusinessException(TransferErrorCode.RESOURCE_NOT_FOUND);
        }
        return new TransferReadResponse(entity);
    }

    @Transactional(readOnly = true)
    public List<TransferReadResponse> readList(Long memberId, Long accountId, int page, int size) {
        validateMemberId(memberId);
        if (accountId == null || accountId <= 0) {
            throw new BusinessException(TransferErrorCode.INVALID_ACCOUNT_ID);
        }
        if (page < 0 || size < 1 || size > 100) {
            throw new BusinessException(TransferErrorCode.INVALID_PAGE);
        }
        if (transferRepository.countOwnedAccount(accountId, memberId) == 0) {
            throw new BusinessException(TransferErrorCode.RESOURCE_NOT_FOUND);
        }
        // int 곱셈의 범위 초과를 피하기 위해 먼저 long으로 변환한다.
        long offset = (long) page * size;
        List<TransferEntity> entities = transferRepository.findOwnedRequests(accountId, memberId, size, offset);
        List<TransferReadResponse> responses = new ArrayList<>();
        for (TransferEntity entity : entities) {
            responses.add(new TransferReadResponse(entity));
        }
        return responses;
    }

    private void validateMemberId(Long memberId) {
        if (memberId == null || memberId <= 0) {
            throw new BusinessException(CommonErrorCode.UNAUTHORIZED);
        }
    }
}
