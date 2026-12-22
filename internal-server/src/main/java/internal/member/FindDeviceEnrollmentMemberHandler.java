package internal.member;

import internal.common.exception.BusinessException;
import internal.common.exception.CommonErrorCode;
import internal.queue.QueueHandler;
import internal.queue.QueueJson;
import internal.queue.QueueMessage;
import internal.queue.QueueReply;
import internal.queue.QueueTypes;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
class FindDeviceEnrollmentMemberHandler implements QueueHandler {
    private final MemberService members;
    private final QueueJson json;

    @Override
    public String type() {
        return QueueTypes.FIND_DEVICE_ENROLLMENT_MEMBER;
    }

    @Override
    public QueueReply handle(QueueMessage message) {
        PhoneLookup request = json.read(message.body(), PhoneLookup.class);
        if (request.phone() == null || !request.phone().matches("01[016789][0-9]{7,8}")) {
            throw new BusinessException(CommonErrorCode.INVALID_INPUT);
        }
        return QueueReply.ok(200, json.write(new MemberMatch(
                members.findDeviceEnrollmentMember(request.phone()))));
    }

    record PhoneLookup(String phone) {}
    record MemberMatch(Long memberId) {}
}
