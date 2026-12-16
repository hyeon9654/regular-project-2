package internal.member;

import internal.common.exception.BusinessException;
import internal.common.exception.CommonErrorCode;
import internal.member.dto.SamePersonRequest;
import internal.member.dto.SamePersonResponse;
import internal.queue.QueueHandler;
import internal.queue.QueueJson;
import internal.queue.QueueMessage;
import internal.queue.QueueReply;
import internal.queue.QueueTypes;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

// 큐 처리기: 신분증 이름·생년월일이 회원과 같은지 (예전 MemberController.checkSamePerson 자리)
@Component
@RequiredArgsConstructor
class SamePersonHandler implements QueueHandler {                    // 처리기 약속을 지킴

    private final MemberService memberService;                       // 실제 비교는 서비스가 함
    private final QueueJson queueJson;                               // 본문 풀기·답 만들기 도구

    @Override
    public String type() {
        return QueueTypes.SAME_PERSON;                               // 나는 "SAME_PERSON" 담당
    }

    @Override
    public QueueReply handle(QueueMessage message) {
        if (message.memberId() == null) {                            // 누구인지 없으면 비교할 수 없음
            throw new BusinessException(CommonErrorCode.INVALID_INPUT); // 400
        }
        SamePersonRequest request = queueJson.read(message.body(), SamePersonRequest.class); // 글자 → 객체 + 칸 검사
        SamePersonResponse response = memberService.checkSamePerson(message.memberId(), request); // 비교 (없는 회원이면 404)
        return QueueReply.ok(200, queueJson.write(response));        // {same: true/false} 를 성공 답으로
    }
}