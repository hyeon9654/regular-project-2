package external.auth;

import external.common.exception.ErrorCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

@Getter
@RequiredArgsConstructor
public enum StaffAuthErrorCode implements ErrorCode {

    LOGIN_FAIL(HttpStatus.UNAUTHORIZED, "사번 또는 비밀번호가 맞지 않습니다"),               // 401 사번이 없거나 비번이 틀림 (어느 쪽인지 안 알려 줌)
    PASSWORD_LOCKED(HttpStatus.LOCKED, "비밀번호를 5번 틀렸습니다. 30분 뒤에 다시 해 주세요"), // 423 30분 잠금 중
    PASSWORD_NOT_DONE(HttpStatus.BAD_REQUEST, "사번과 비밀번호를 먼저 확인해 주세요"),        // 400 비번 통과 없이 인증번호부터 보냄, 또는 5분 지남
    NO_ROLE(HttpStatus.FORBIDDEN, "직원 권한이 없습니다"),                                   // 403 지금 판 직급이 없음 (퇴사 등)
    DEMO_CLOSED(HttpStatus.FORBIDDEN, "체험 로그인이 끝났습니다");                           // 403 스위치가 꺼졌거나 체험 기간이 지남

    private final HttpStatus status;            // 응답에 쓸 HTTP 상태
    private final String message;               // 화면에 보여 줄 문구
}