package external.transfer;

import external.transfer.dto.TransferCreateRequest;

interface TransferRiskCheck {
    // 확정된 승인만 정상 반환한다. 보류나 오류는 예외를 던져 원장 호출을 막는다.
    void requireApproval(TransferCreateRequest request);
}
