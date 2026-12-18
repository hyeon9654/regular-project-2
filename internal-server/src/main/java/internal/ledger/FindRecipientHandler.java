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

// 큐 처리기: 받는 사람 찾기 (예전 POST /internal/ledger/recipients/lookup 이 하던 일)
@Component                                                           // 스프링이 만들어 둠 → QueueWorker가 모아 감
@RequiredArgsConstructor
class FindRecipientHandler implements QueueHandler {                 // 처리기 약속을 지킴

    private final LedgerService ledgerService;                       // 실제 찾기·이름 가리기는 원장 서비스가 함
    private final QueueJson queueJson;                               // 본문 풀기·답 만들기 도구

    @Override
    public String type() {
        return QueueTypes.FIND_RECIPIENT;                            // 나는 "FIND_RECIPIENT" 담당
    }

    @Override
    public QueueReply handle(QueueMessage message) {
        Long memberId = message.memberId();                          // 누가 물었는지 (로그인한 고객만 찾을 수 있게)
        if (memberId == null || memberId <= 0) {                     // 누구인지 없거나 이상하면
            throw new BusinessException(CommonErrorCode.INVALID_INPUT); // 400
        }
        LedgerService.RecipientLookup request =
                queueJson.read(message.body(), LedgerService.RecipientLookup.class); // 본문 {"accountNo": "..."} 풀기
        LedgerRecipient recipient = ledgerService.recipient(request.accountNo());  // 형식 틀림 400, 없으면 404
        return QueueReply.ok(200, queueJson.write(recipient));       // 계좌번호와 가린 이름을 글자로 바꿔 성공 답
    }
}
