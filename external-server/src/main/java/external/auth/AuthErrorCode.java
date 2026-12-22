package external.auth;

import external.common.exception.ErrorCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

@Getter
@RequiredArgsConstructor
public enum AuthErrorCode implements ErrorCode {

    DEVICE_NOT_REGISTERED(HttpStatus.UNAUTHORIZED, "등록되지 않은 기기입니다"),                  // 401
    PIN_LOCKED(HttpStatus.LOCKED, "간편비밀번호가 잠겼습니다. 본인 확인 후 다시 설정해 주세요"),      // 423
    PIN_MISMATCH(HttpStatus.UNAUTHORIZED, "간편비밀번호가 일치하지 않습니다"),                   // 401
    OTP_NOT_DONE(HttpStatus.BAD_REQUEST, "문자 인증을 먼저 완료해 주세요"),                       // 400 문자 인증을 안 했거나 10분이 지남
    DEVICE_TAKEN(HttpStatus.CONFLICT, "이미 다른 계정에 등록된 기기입니다"),                       // 409 이 기기를 다른 회원이 쓰고 있음
    ALREADY_SIGNED_UP(HttpStatus.CONFLICT, "이미 가입된 회원입니다"), // 409 이 번호·사람으로 이미 가입함
    PHONE_TAKEN(HttpStatus.CONFLICT, "다른 회원이 쓰고 있는 연락처입니다"),           // 409 서버2 원장에 이 번호의 주인이 다른 사람으로 있음
    PIN_NOT_FOUND(HttpStatus.UNAUTHORIZED, "간편비밀번호가 없습니다. 다시 가입해 주세요"),       // 401 토큰은 있는데 credential 줄이 없음
    DEVICE_ENROLLMENT_INVALID(HttpStatus.BAD_REQUEST, "인증번호를 확인하거나 새 번호를 받아 주세요"),
    DEVICE_ENROLLMENT_RESTART(HttpStatus.CONFLICT, "기기 등록을 완료하지 못했어요. 인증번호를 다시 받아 주세요"),
    DEVICE_ENROLLMENT_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "기기 등록을 처리하지 못했어요. 잠시 뒤 다시 시도해 주세요");


    private final HttpStatus status;            // 응답에 쓸 HTTP 상태
    private final String message;               // 앱에 보여 줄 문구
}
