package external.auth;

import external.auth.dto.InternalMemberRequest;
import external.auth.dto.InternalMemberResponse;
import external.common.exception.BusinessException;
import external.common.exception.InternalErrorCode;
import external.queue.LedgerQueue;
import external.queue.QueueAnswerException;
import external.queue.QueueTypes;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

// 서버2에 회원가입을 보내는 곳 (Redis 큐)
@Slf4j
@Service
@RequiredArgsConstructor
class SignupSendService {

    private final LedgerQueue ledgerQueue;                          // 서버2에 묻고 답을 받는 도구

    // 서버2에 회원 추가 요청 (새 회원 201, 같은 사람 재전송 200)
    InternalMemberResponse addMember(InternalMemberRequest request) {
        InternalMemberResponse response;
        try {
            response = ledgerQueue.ask(QueueTypes.ADD_MEMBER, null, request, InternalMemberResponse.class); // 가입 전이라 회원 ID는 null
        } catch (QueueAnswerException error) {                      // 서버2가 실패로 답함
            if ("PHONE_TAKEN".equals(error.getCode())) {            // 이 번호의 주인이 다른 사람
                throw new BusinessException(AuthErrorCode.PHONE_TAKEN);        // 409
            }
            if ("TRY_AGAIN".equals(error.getCode())) {              // 서버2가 회원 코드를 계속 못 만듦
                throw new BusinessException(InternalErrorCode.LEDGER_DOWN);    // 503 잠시 후 다시
            }
            log.warn("회원 추가 실패 답: {}", error.getMessage());    // 예상 못 한 코드 (예: "INVALID_INPUT (400)")
            throw new BusinessException(InternalErrorCode.LEDGER_BAD_ANSWER);  // 502
        }
        if (response.memberId() == null) {                          // 답은 왔는데 회원 ID가 비었음
            throw new BusinessException(InternalErrorCode.LEDGER_BAD_ANSWER);
        }
        return response;
    }
}