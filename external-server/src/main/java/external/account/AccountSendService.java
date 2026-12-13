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

import java.util.Optional;

// 서버2에 계좌 개설을 보내는 곳 (Redis 큐)
@Slf4j
@Service
@RequiredArgsConstructor
class AccountSendService {

    private final LedgerQueue ledgerQueue;                                     // 서버2에 묻고 답을 받는 도구

    // 서버2에 계좌 개설을 맡긴다. 5초 안에 끝나면 결과, 아니면 빈 상자 (서버2가 나중에 만듦) (submitAccount = 계좌 개설 맡기기)
    Optional<InternalAccountResponse> submitAccount(String requestId, InternalAccountRequest request) {
        Optional<InternalAccountResponse> response;
        try {
            response = ledgerQueue.submit(requestId, QueueTypes.OPEN_ACCOUNT, request.memberId(),
                    request, InternalAccountResponse.class);                   // 마감 없이 보냄 (요청번호는 부른 쪽이 만듦)
        } catch (QueueAnswerException error) {                                 // 서버2가 실패로 답함 (addAccount와 같음)
            if ("TRY_AGAIN".equals(error.getCode())) {                         // 서버2가 계좌번호를 계속 못 만듦
                throw new BusinessException(InternalErrorCode.LEDGER_DOWN);    // 503 잠시 후 다시
            }
            log.warn("계좌 개설 실패 답: {}", error.getMessage());              // 예상 못 한 코드는 로그로
            throw new BusinessException(InternalErrorCode.LEDGER_BAD_ANSWER);  // 502
        }
        if (response.isPresent() && response.get().accountNo() == null) {     // 답은 왔는데 계좌번호가 비었음
            throw new BusinessException(InternalErrorCode.LEDGER_BAD_ANSWER);  // 502
        }
        return response;                                                       // 차 있으면 끝남, 비었으면 접수만 됨
    }
}