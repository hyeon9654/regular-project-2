package internal.account;

import internal.account.dto.AccountSummary;
import internal.ledger.LedgerRepository;
import internal.common.exception.BusinessException;
import internal.common.exception.CommonErrorCode;
import internal.queue.QueueHandler;
import internal.queue.QueueJson;
import internal.queue.QueueMessage;
import internal.queue.QueueReply;
import internal.queue.QueueTypes;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

// 큐 처리기: 내 계좌 목록 찾기 (예전 GET /internal/accounts 가 하던 일)
@Component                                                           // 스프링이 만들어 둠 → QueueWorker가 모아 감
@RequiredArgsConstructor
class FindAccountsHandler implements QueueHandler {                  // 처리기 약속을 지킴

    private final LedgerRepository ledgerRepository;               // 계좌 찾기 (DB2 account)
    private final QueueJson queueJson;                               // 답 만들기 도구

    @Override
    public String type() {
        return QueueTypes.FIND_ACCOUNTS;                             // 나는 "FIND_ACCOUNTS" 담당
    }

    @Override
    public QueueReply handle(QueueMessage message) {
        Long memberId = message.memberId();                          // 누가 물었는지
        if (memberId == null || memberId <= 0) {                     // 누구인지 없거나 이상하면 찾을 수 없음
            throw new BusinessException(CommonErrorCode.INVALID_INPUT); // 400
        }
        List<AccountSummary> accounts = ledgerRepository.findOwnedAccounts(memberId); // 그 회원의 계좌 목록 (번호 순)
        return QueueReply.ok(200, queueJson.write(accounts));        // 목록을 글자로 바꿔 성공 답
    }
}
