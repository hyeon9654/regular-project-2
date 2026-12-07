package com.bank.external.idcard;

import com.bank.external.common.exception.ErrorCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

// 신분증 확인 때 나는 에러
@Getter
@RequiredArgsConstructor
public enum IdCardErrorCode implements ErrorCode {
    IMAGE_WRONG(HttpStatus.BAD_REQUEST, "사진 파일을 다시 확인해 주세요"),                     // 400 사진이 없거나 jpg·png가 아님
    TEXT_NOT_FOUND(HttpStatus.UNPROCESSABLE_ENTITY, "신분증 글자를 읽지 못했습니다. 다시 찍어 주세요"), // 422 사진은 받았지만 이름·생년월일을 못 찾음
    READ_FAILED(HttpStatus.BAD_GATEWAY, "신분증을 읽는 중 문제가 생겼습니다"),                 // 502 구글 Vision이 실패함
    READ_NOT_FOUND(HttpStatus.BAD_REQUEST, "신분증을 먼저 찍어 주세요"),                      // 400 읽은 값이 없거나 10분 지남
    NOT_SAME_PERSON(HttpStatus.BAD_REQUEST, "가입한 정보와 신분증이 다릅니다"),                // 400 이름·생년월일이 회원과 다름
    IDCARD_NOT_DONE(HttpStatus.BAD_REQUEST, "신분증 확인을 먼저 해 주세요");                   // 400 신분증 확인 없이 계좌 개설

    private final HttpStatus status;
    private final String message;
}