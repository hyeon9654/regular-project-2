package internal.member;

import internal.member.dto.MemberAddRequest;
import internal.member.dto.MemberAddResponse;
import internal.queue.QueueHandler;
import internal.queue.QueueJson;
import internal.queue.QueueMessage;
import internal.queue.QueueReply;
import internal.queue.QueueTypes;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

// 큐 처리기: 회원 추가 (예전 MemberController.addMember 자리)
@Component                                                          // 스프링이 만들어 둠 → 일꾼이 처리기 목록으로 받아 감
@RequiredArgsConstructor
class AddMemberHandler implements QueueHandler {                    // 처리기 약속을 지킴

    private final MemberService memberService;                      // 실제 회원 추가는 서비스가 함
    private final QueueJson queueJson;                              // 본문 풀기·답 만들기 도구

    @Override
    public String type() {
        return QueueTypes.ADD_MEMBER;                               // 나는 "ADD_MEMBER" 담당
    }

    @Override
    public QueueReply handle(QueueMessage message) {
        MemberAddRequest request = queueJson.read(message.body(), MemberAddRequest.class); // 글자 → 객체 + 칸 검사
        MemberAddResponse response = memberService.addMember(request);                     // 회원 추가
        int status = response.created() ? 201 : 200;                                       // 새 회원 201, 같은 사람 재전송 200
        return QueueReply.ok(status, queueJson.write(response));                           // 결과를 글자로 바꿔 성공 답
    }
}