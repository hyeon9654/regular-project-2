package external.account;

import external.common.exception.ErrorCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

// 계좌 개설 때 나는 에러
@Getter
@RequiredArgsConstructor
public enum AccountErrorCode implements ErrorCode {
    OPEN_NOT_FOUND(HttpStatus.NOT_FOUND, "진행 중인 계좌 개설이 없어요"),                      // 404 쪽지가 없음 (안 했거나 이미 끝남)
    OPEN_IN_PROGRESS(HttpStatus.CONFLICT, "계좌 개설을 처리하고 있어요. 잠시 후 확인해 주세요");  // 409 이미 접수된 개설 요청이 있음 (따닥, 또 신청)

    private final HttpStatus status;                // 응답 상태 숫자
    private final String message;                   // 앱에 보여 줄 문구
}