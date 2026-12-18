package internal.ledger;

import internal.common.exception.BusinessException;
import internal.common.exception.CommonErrorCode;
import internal.ledger.dto.LedgerRecipient;
import internal.queue.QueueHandler;
import internal.queue.QueueJson;
import internal.queue.QueueMessage;
import internal.queue.QueueReply;
import internal.queue.QueueTypes;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

// 큐 처리기: 최근 보낸 받는 사람 목록 (예전 GET /internal/ledger/recipients/recent 가 하던 일)
@Component                                                           // 스프링이 만들어 둠 → QueueWorker가 모아 감
@RequiredArgsConstructor
class FindRecentHandler implements QueueHandler {                    // 처리기 약속을 지킴

    private final LedgerService ledgerService;                       // 실제 찾기·이름 가리기는 원장 서비스가 함
    private final QueueJson queueJson;                               // 답 만들기 도구

    @Override
    public String type() {
        return QueueTypes.FIND_RECENT;                               // 나는 "FIND_RECENT" 담당
    }

    @Override
    public QueueReply handle(QueueMessage message) {
        Long memberId = message.memberId();                          // 누구의 최근 목록인지
        if (memberId == null || memberId <= 0) {                     // 누구인지 없거나 이상하면
            throw new BusinessException(CommonErrorCode.INVALID_INPUT); // 400
        }
        List<LedgerRecipient> recipients = ledgerService.recentRecipients(memberId); // 그 회원이 최근 보낸 받는 사람들
        return QueueReply.ok(200, queueJson.write(recipients));      // 목록을 글자로 바꿔 성공 답
    }
}
