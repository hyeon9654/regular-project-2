package external.rule;

import external.common.exception.ErrorCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

@Getter
@RequiredArgsConstructor
public enum RuleErrorCode implements ErrorCode {   // 업무 규정 도우미 실패 목록

    RULE_NO_ANSWER(HttpStatus.BAD_GATEWAY, "규정 도우미가 답하지 못했습니다. 잠시 후 다시 물어봐 주세요"), // 502 서버3 실패, 50초 안에 답 없음, Redis 오류
    RULE_OFF(HttpStatus.SERVICE_UNAVAILABLE, "규정 도우미를 쓸 수 없습니다");                              // 503 작업 큐 설정(ai.jobs.redis.url)이 비어 있음

    private final HttpStatus status;   // 응답에 쓸 HTTP 상태
    private final String message;      // 화면에 보여 줄 문구
}