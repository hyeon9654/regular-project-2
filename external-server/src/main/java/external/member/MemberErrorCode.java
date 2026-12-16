package external.member;

import external.common.exception.ErrorCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

// 회원정보 보기·수정 때 나는 에러
@Getter
@RequiredArgsConstructor
enum MemberErrorCode implements ErrorCode {
    MEMBER_NOT_FOUND(HttpStatus.NOT_FOUND, "회원을 찾을 수 없습니다"),   // 404 원장에 이 회원이 없음
    MEMBER_LEFT(HttpStatus.CONFLICT, "탈퇴한 회원입니다");               // 409 이미 탈퇴함

    private final HttpStatus status;
    private final String message;
}