package external.idcard;

import external.common.exception.ErrorCode;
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
    IDCARD_NOT_DONE(HttpStatus.BAD_REQUEST, "신분증 확인을 먼저 해 주세요"),                   // 400 신분증 확인 없이 계좌 개설
    NUMBER_NOT_FOUND(HttpStatus.UNPROCESSABLE_ENTITY, "주민번호 위치를 찾지 못했습니다. 다시 찍어 주세요"), // 422 가릴 뒷자리를 못 찾음
    FACE_NOT_FOUND(HttpStatus.UNPROCESSABLE_ENTITY, "얼굴을 찾지 못했습니다. 다시 찍어 주세요"),  // 422 셀카에서 얼굴을 못 찾음
    FACE_FAILED(HttpStatus.BAD_GATEWAY, "얼굴을 확인하는 중 문제가 생겼습니다"),                 // 502 AWS가 실패함 (연결, 키, 시간 초과)
    FACE_NOT_SAME(HttpStatus.BAD_REQUEST, "신분증 사진과 얼굴이 다릅니다. 다시 찍어 주세요"),              // 400 닮은 점수가 기준보다 낮음
    FACE_TRY_OVER(HttpStatus.TOO_MANY_REQUESTS, "얼굴 확인을 너무 많이 했습니다. 1시간 뒤 다시 해 주세요"),  // 429 1시간에 5번을 넘김
    FACE_NOT_DONE(HttpStatus.BAD_REQUEST, "얼굴 확인을 먼저 해 주세요"),                          // 400 얼굴 확인 없이 계좌 개설
    PHOTO_SAVE_FAILED(HttpStatus.BAD_GATEWAY, "신분증을 저장하는 중 문제가 생겼습니다");             // 502 S3에 올리지 못함

    private final HttpStatus status;
    private final String message;
}