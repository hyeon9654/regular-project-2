package external.idcard;

import external.common.exception.BusinessException;
import external.common.exception.InternalErrorCode;
import external.idcard.dto.SamePersonRequest;
import external.idcard.dto.SamePersonResponse;
import external.queue.LedgerQueue;
import external.queue.QueueAnswerException;
import external.queue.QueueTypes;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

// 서버2에 같은 사람인지 묻는 곳 (Redis 큐)
@Slf4j
@Service
@RequiredArgsConstructor
class SamePersonSendService {

    private final LedgerQueue ledgerQueue;

    // 신분증 값이 이 회원과 같은 사람인지 (같으면 true)
    boolean check(Long memberId, IdCardInfo info) {
        SamePersonResponse response;
        try {
            response = ledgerQueue.ask(QueueTypes.SAME_PERSON, memberId,
                    SamePersonRequest.from(info), SamePersonResponse.class); // 회원 ID는 큐 칸으로, 이름·생년월일은 본문으로
        } catch (QueueAnswerException error) {                        // 서버2가 실패로 답함 (404 없는 회원, 400 칸 틀림)
            log.warn("같은 사람 확인 실패 답: {}", error.getMessage()); // 무슨 코드였는지 로그로 남김
            throw new BusinessException(InternalErrorCode.LEDGER_BAD_ANSWER);  // 502
        }
        if (response == null || response.same() == null) {            // 답은 왔는데 칸이 비었음
            throw new BusinessException(InternalErrorCode.LEDGER_BAD_ANSWER);  // 502
        }
        return response.same();
    }
}