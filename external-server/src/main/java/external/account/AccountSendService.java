package external.account;

import external.account.dto.InternalAccountRequest;
import external.account.dto.InternalAccountResponse;
import external.common.exception.BusinessException;
import external.common.exception.InternalErrorCode;
import external.queue.LedgerQueue;
import external.queue.QueueAnswerException;
import external.queue.QueueTypes;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

// 서버2에 계좌 개설을 보내는 곳 (Redis 큐)
@Slf4j
@Service
@RequiredArgsConstructor
class AccountSendService {

    private final LedgerQueue ledgerQueue;                                     // 서버2에 묻고 답을 받는 도구

    // 서버2에 계좌 추가 요청 (항상 201)
    InternalAccountResponse addAccount(InternalAccountRequest request) {       // addAccount = 계좌 추가
        InternalAccountResponse response;
        try {
            response = ledgerQueue.ask(QueueTypes.OPEN_ACCOUNT, request.memberId(),
                    request, InternalAccountResponse.class);                   // 회원 ID는 큐 칸에도, 본문에도 들어감
        } catch (QueueAnswerException error) {                                 // 서버2가 실패로 답함
            if ("TRY_AGAIN".equals(error.getCode())) {                         // 서버2가 계좌번호를 계속 못 만듦
                throw new BusinessException(InternalErrorCode.LEDGER_DOWN);    // 503 잠시 후 다시
            }
            log.warn("계좌 개설 실패 답: {}", error.getMessage());              // 예상 못 한 코드는 로그로
            throw new BusinessException(InternalErrorCode.LEDGER_BAD_ANSWER);  // 502
        }
        if (response == null || response.accountNo() == null) {               // 답은 왔는데 내용이 비었음
            throw new BusinessException(InternalErrorCode.LEDGER_BAD_ANSWER);  // 502
        }
        return response;
    }
}