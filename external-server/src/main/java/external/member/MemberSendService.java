package external.member;

import external.common.exception.BusinessException;
import external.common.exception.InternalErrorCode;
import external.member.dto.InfoChangeRequest;
import external.member.dto.InternalInfoRequest;
import external.member.dto.MyInfoResponse;
import external.queue.LedgerQueue;
import external.queue.QueueAnswerException;
import external.queue.QueueTypes;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

// 서버2에 회원정보를 묻고 바꾸는 곳 (Redis 큐)
@Slf4j
@Service
@RequiredArgsConstructor
class MemberSendService {

    private final LedgerQueue ledgerQueue;                          // 서버2에 묻고 답을 받는 도구

    // 내 정보 보기
    MyInfoResponse findInfo(Long memberId) {
        try {
            return check(ledgerQueue.ask(QueueTypes.FIND_PROFILE, memberId,
                    null, MyInfoResponse.class));                   // 본문 없음, 회원 ID만 큐 칸으로
        } catch (QueueAnswerException error) {                      // 서버2가 실패로 답함
            throw toError(error);                                   // 서버1 에러로 바꿔 던짐
        }
    }

    // 이메일·주소 바꾸기 (PIN 확인은 서비스가 먼저 끝냄)
    MyInfoResponse changeInfo(Long memberId, InfoChangeRequest request) {
        try {
            return check(ledgerQueue.ask(QueueTypes.CHANGE_INFO, memberId,
                    InternalInfoRequest.from(request), MyInfoResponse.class)); // PIN을 뺀 두 칸만 보냄
        } catch (QueueAnswerException error) {
            throw toError(error);
        }
    }

    // 답은 왔는데 비었으면 502
    private MyInfoResponse check(MyInfoResponse response) {
        if (response == null || response.memberNo() == null) {      // 회원 코드가 없으면 깨진 답
            throw new BusinessException(InternalErrorCode.LEDGER_BAD_ANSWER); // 502
        }
        return response;
    }

    // 서버2 실패 코드 → 서버1 에러
    private BusinessException toError(QueueAnswerException error) {
        if ("MEMBER_NOT_FOUND".equals(error.getCode())) {           // 원장에 회원이 없음
            return new BusinessException(MemberErrorCode.MEMBER_NOT_FOUND); // 404
        }
        if ("MEMBER_LEFT".equals(error.getCode())) {                // 탈퇴한 회원
            return new BusinessException(MemberErrorCode.MEMBER_LEFT);      // 409
        }
        log.warn("회원정보 실패 답: {}", error.getMessage());        // 예상 못 한 코드 (예: "INVALID_INPUT (400)")
        return new BusinessException(InternalErrorCode.LEDGER_BAD_ANSWER);  // 502
    }
}