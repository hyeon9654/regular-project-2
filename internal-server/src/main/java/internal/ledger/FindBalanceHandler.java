package internal.ledger;

import internal.common.exception.BusinessException;
import internal.common.exception.CommonErrorCode;
import internal.ledger.dto.BalanceAsk;
import internal.ledger.dto.LedgerEntryResponse;
import internal.queue.QueueHandler;
import internal.queue.QueueJson;
import internal.queue.QueueMessage;
import internal.queue.QueueReply;
import internal.queue.QueueTypes;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

// 큐 처리기: 계좌 잔액 찾기 (예전 GET /internal/ledger/accounts/{id}/balance 가 하던 일)
@Component                                                           // 스프링이 만들어 둠 → QueueWorker가 모아 감
@RequiredArgsConstructor
class FindBalanceHandler implements QueueHandler {                   // 처리기 약속을 지킴

    private final LedgerService ledgerService;                       // 실제 찾기는 원장 서비스가 함
    private final QueueJson queueJson;                               // 본문 풀기·답 만들기 도구

    @Override
    public String type() {
        return QueueTypes.FIND_BALANCE;                              // 나는 "FIND_BALANCE" 담당
    }

    @Override
    public QueueReply handle(QueueMessage message) {
        Long memberId = message.memberId();                          // 누가 물었는지 (자기 계좌만 볼 수 있게)
        if (memberId == null || memberId <= 0) {                     // 누구인지 없거나 이상하면
            throw new BusinessException(CommonErrorCode.INVALID_INPUT); // 400
        }
        BalanceAsk ask = queueJson.read(message.body(), BalanceAsk.class); // 본문 {"accountId": 1} 풀기
        LedgerEntryResponse balance = ledgerService.readBalance(memberId, ask.accountId()); // 남의 계좌면 404
        return QueueReply.ok(200, queueJson.write(balance));         // 최신 잔액 줄을 글자로 바꿔 성공 답
    }
}
