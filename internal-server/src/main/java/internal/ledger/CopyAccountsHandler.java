package internal.ledger;

import internal.common.exception.BusinessException;
import internal.common.exception.CommonErrorCode;
import internal.ledger.dto.CopyAsk;
import internal.ledger.dto.LedgerPosting;
import internal.queue.QueueHandler;
import internal.queue.QueueJson;
import internal.queue.QueueMessage;
import internal.queue.QueueReply;
import internal.queue.QueueTypes;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

// 큐 처리기: 사본용 계좌 한 쪽 (예전 GET /internal/ledger/copies/accounts 가 하던 일)
@Component                                                           // 스프링이 만들어 둠 → QueueWorker가 모아 감
@RequiredArgsConstructor
class CopyAccountsHandler implements QueueHandler {                  // 처리기 약속을 지킴

    private final LedgerCopySource copySource;                       // 사본용 원장 읽기
    private final QueueJson queueJson;                               // 본문 풀기·답 만들기 도구

    @Override
    public String type() {
        return QueueTypes.COPY_ACCOUNTS;                             // 나는 "COPY_ACCOUNTS" 담당
    }

    @Override
    public QueueReply handle(QueueMessage message) {                 // 서버끼리 하는 일이라 회원 번호는 안 봄
        CopyAsk ask = queueJson.read(message.body(), CopyAsk.class); // 본문 {"after":0,"upper":10,"size":200} 풀기
        if (ask.isWrong()) {                                         // 범위나 줄 수가 말이 안 되면
            throw new BusinessException(CommonErrorCode.INVALID_INPUT); // 400
        }
        List<LedgerPosting.Account> accounts = copySource.accounts(ask.after(), ask.upper(), ask.size()); // after 다음부터 size 줄
        return QueueReply.ok(200, queueJson.write(accounts));        // 계좌 목록을 글자로 바꿔 성공 답
    }
}
