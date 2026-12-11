package internal.member;

import internal.common.exception.ErrorCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

// 회원 등록 때 나는 에러
@Getter
@RequiredArgsConstructor
enum MemberErrorCode implements ErrorCode {
    PHONE_TAKEN(HttpStatus.CONFLICT, "다른 회원이 쓰고 있는 연락처입니다"),         // 409 이 번호의 주인이 다른 사람
    TRY_AGAIN(HttpStatus.SERVICE_UNAVAILABLE, "잠시 후 다시 시도하세요"),           // 503 회원 코드가 계속 겹침
    MEMBER_NOT_FOUND(HttpStatus.NOT_FOUND, "회원을 찾을 수 없습니다"),       // 404 이 회원 번호가 원장에 없음
    MEMBER_LEFT(HttpStatus.CONFLICT, "탈퇴한 회원입니다");                  // 409 최신 판이 탈퇴 줄

    private final HttpStatus status;
    private final String message;
}