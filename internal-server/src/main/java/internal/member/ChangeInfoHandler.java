package internal.member;

import internal.common.exception.BusinessException;
import internal.common.exception.CommonErrorCode;
import internal.member.dto.InfoChangeRequest;
import internal.member.dto.ProfileResponse;
import internal.queue.QueueHandler;
import internal.queue.QueueJson;
import internal.queue.QueueMessage;
import internal.queue.QueueReply;
import internal.queue.QueueTypes;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

// 큐 처리기: 이메일·주소 바꾸기
@Component
@RequiredArgsConstructor
class ChangeInfoHandler implements QueueHandler {                    // 처리기 약속을 지킴

    private final MemberService memberService;                       // 실제 바꾸기는 서비스가 함
    private final QueueJson queueJson;                               // 본문 풀기·답 만들기 도구

    @Override
    public String type() {
        return QueueTypes.CHANGE_INFO;                               // 나는 "CHANGE_INFO" 담당
    }

    @Override
    public QueueReply handle(QueueMessage message) {
        if (message.memberId() == null) {                            // 누구인지 없으면 바꿀 수 없음
            throw new BusinessException(CommonErrorCode.INVALID_INPUT); // 400
        }
        InfoChangeRequest request = queueJson.read(message.body(), InfoChangeRequest.class); // 글자 → 객체 + 칸 검사 (주소 비면 400)
        ProfileResponse response = memberService.changeInfo(message.memberId(), request);    // 다음 판 저장 (바뀐 게 없으면 그대로)
        return QueueReply.ok(200, queueJson.write(response));        // 바뀐 정보를 성공 답으로
    }
}