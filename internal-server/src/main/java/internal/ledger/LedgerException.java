package internal.ledger;

import internal.common.exception.BusinessException;
import lombok.Getter;

// RuntimeException이 트랜잭션 밖으로 전달되면 Spring이 그 요청의 변경을 롤백한다.
@Getter                                                 // getErrorCode()를 LedgerErrorCode 모양으로 만들어 줌
class LedgerException extends BusinessException {       // BusinessException을 물려받음 → 큐 일꾼이 업무 실패로 알아봄
    private final LedgerErrorCode errorCode;             // 원장 전용 코드 (원장 컨트롤러가 이 모양으로 씀)

    LedgerException(LedgerErrorCode errorCode) {
        super(errorCode);                                // 부모에게 코드를 넘김 → 부모가 메시지와 코드를 담음
        this.errorCode = errorCode;                      // 내 칸에도 담음
    }
}
