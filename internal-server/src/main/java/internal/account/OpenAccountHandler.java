package internal.account;

import internal.account.dto.AccountOpenRequest;
import internal.account.dto.AccountOpenResponse;
import internal.queue.QueueHandler;
import internal.queue.QueueJson;
import internal.queue.QueueMessage;
import internal.queue.QueueReply;
import internal.queue.QueueTypes;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

// 큐 처리기: 계좌 개설 (예전 AccountController.openAccount 자리)
@Component
@RequiredArgsConstructor
class OpenAccountHandler implements QueueHandler {                   // 처리기 약속을 지킴

    private final AccountService accountService;                     // 실제 개설은 서비스가 함
    private final QueueJson queueJson;                               // 본문 풀기·답 만들기 도구

    @Override
    public String type() {
        return QueueTypes.OPEN_ACCOUNT;                              // 나는 "OPEN_ACCOUNT" 담당
    }

    @Override
    public QueueReply handle(QueueMessage message) {
        AccountOpenRequest request = queueJson.read(message.body(), AccountOpenRequest.class); // 글자 → 객체 + 칸 검사 (회원 ID·비번 해시)
        AccountOpenResponse response = accountService.openAccount(request, message.id());            // 계좌 만들기 (번호 계속 겹치면 503 TRY_AGAIN)
        return QueueReply.ok(201, queueJson.write(response));                                  // 새로 만들었든 찾았든 201
    }
}