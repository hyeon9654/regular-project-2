package external.workstation;

import external.common.exception.ErrorCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

@Getter
@RequiredArgsConstructor
public enum WorkstationErrorCode implements ErrorCode {

    DEVICE_NOT_REGISTERED(HttpStatus.FORBIDDEN, "등록된 회사 PC가 아닙니다"),       // 403 인증서가 없거나 표에 없는 PC
    DEVICE_REVOKED(HttpStatus.FORBIDDEN, "해지된 PC입니다. 팀장에게 문의해 주세요"), // 403 표에 있지만 "해지" 상태
    LEADER_ONLY(HttpStatus.FORBIDDEN, "팀장만 할 수 있습니다"),                     // 403 사원이 PC 등록·목록·해지를 하려 함
    DEMO_BLOCKED(HttpStatus.FORBIDDEN, "체험 계정은 PC를 등록하거나 해지할 수 없습니다"), // 403 누구나 들어오는 계정이 회사 PC를 막지 못하게
    PC_NOT_FOUND(HttpStatus.NOT_FOUND, "없는 PC입니다"),                           // 404 해지하려는 이름이 표에 없음
    PC_NAME_USED(HttpStatus.CONFLICT, "이미 등록된 PC 이름입니다"),                 // 409 "등록" 상태인 이름으로 또 등록
    PC_ALREADY_STOPPED(HttpStatus.CONFLICT, "이미 해지된 PC입니다"),                // 409 해지된 PC를 또 해지
    CERT_MAKE_FAIL(HttpStatus.INTERNAL_SERVER_ERROR, "PC 인증서를 만들지 못했습니다"); // 500 키·인증서·pfx를 만들다 실패

    private final HttpStatus status;            // 응답에 쓸 HTTP 상태
    private final String message;               // 화면에 보여 줄 문구
}