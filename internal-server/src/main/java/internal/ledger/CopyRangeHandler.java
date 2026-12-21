package internal.ledger;

import internal.ledger.dto.LedgerCopyBounds;
import internal.queue.QueueHandler;
import internal.queue.QueueJson;
import internal.queue.QueueMessage;
import internal.queue.QueueReply;
import internal.queue.QueueTypes;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

// 큐 처리기: 사본 범위 (예전 GET /internal/ledger/copies/bounds 가 하던 일)
@Component                                                           // 스프링이 만들어 둠 → QueueWorker가 모아 감
@RequiredArgsConstructor
class CopyRangeHandler implements QueueHandler {                     // 처리기 약속을 지킴

    private final LedgerCopySource copySource;                       // 사본용 원장 읽기
    private final QueueJson queueJson;                               // 답 만들기 도구

    @Override
    public String type() {
        return QueueTypes.COPY_RANGE;                                // 나는 "COPY_RANGE" 담당
    }

    @Override
    public QueueReply handle(QueueMessage message) {                 // 서버끼리 하는 일이라 회원 번호는 안 봄
        LedgerCopyBounds bounds = copySource.bounds();               // 지금 계좌·거래의 마지막 번호
        return QueueReply.ok(200, queueJson.write(bounds));          // 범위를 글자로 바꿔 성공 답
    }
}
