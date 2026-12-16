package internal.member;

import internal.common.exception.BusinessException;
import internal.common.exception.CommonErrorCode;
import internal.member.dto.ProfileResponse;
import internal.queue.QueueHandler;
import internal.queue.QueueJson;
import internal.queue.QueueMessage;
import internal.queue.QueueReply;
import internal.queue.QueueTypes;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

// 큐 처리기: 내 정보 보기
@Component
@RequiredArgsConstructor
class FindProfileHandler implements QueueHandler {                   // 처리기 약속을 지킴

    private final MemberService memberService;                       // 실제 찾기는 서비스가 함
    private final QueueJson queueJson;                               // 답 만들기 도구

    @Override
    public String type() {
        return QueueTypes.FIND_PROFILE;                              // 나는 "FIND_PROFILE" 담당
    }

    @Override
    public QueueReply handle(QueueMessage message) {
        if (message.memberId() == null) {                            // 누구인지 없으면 찾을 수 없음
            throw new BusinessException(CommonErrorCode.INVALID_INPUT); // 400
        }
        ProfileResponse response = memberService.findProfile(message.memberId()); // 최신 판 (404·409 가능)
        return QueueReply.ok(200, queueJson.write(response));        // 내 정보를 글자로 바꿔 성공 답
    }
}