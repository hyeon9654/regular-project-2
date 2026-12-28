package external.common.exception;

import external.common.log.RequestInfo;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

@Slf4j
@RestControllerAdvice // 모든 컨트롤러의 예외를 받는 창구
public class GlobalExceptionHandler {

    // [A] 우리가 던진 BusinessException -> 봉투 속 사유 그대로
    @ExceptionHandler(BusinessException.class) // 이 타입 예외가 오면 아래 메서드 실행
    public ResponseEntity<ErrorResponse> handleBusiness(BusinessException e) {
        return ErrorResponse.of(e.getErrorCode());
    }

    // [B] @Valid 검사 실패 -> 400
    @ExceptionHandler(MethodArgumentNotValidException.class) // @Valid 실패 시 스프링이 던지는 예외
    public ResponseEntity<ErrorResponse> handleValid(MethodArgumentNotValidException e) {
        return ErrorResponse.of(CommonErrorCode.INVALID_INPUT);
    }

    // [404] 없는 주소 -> 404
    @ExceptionHandler(NoResourceFoundException.class) // 맞는 컨트롤러가 없을 때 던지는 예외
    public ResponseEntity<ErrorResponse> handleNotFound(NoResourceFoundException e) {
        return ErrorResponse.of(CommonErrorCode.NOT_FOUND);
    }

    // [C] 나머지 전부 (버그) -> 500, 자세한 내용은 서버 로그에만
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> handleAll(Exception e) {
        log.error("처리하지 못한 예외", e);
        // 원인은 로그에만 남기고 , 화면에는 로그를 찾을 수 있는 추적번호만 붙인다
        CommonErrorCode code = CommonErrorCode.INTERNAL_ERROR;
        String trace = RequestInfo.shortTrace();
        return ResponseEntity.status(code.getStatus()).body(new ErrorResponse(code.name(),
                trace.isEmpty() ? code.getMessage() : code.getMessage() + " (추적번호 " + trace + ")"));
    }

    // [B-2] JSON 모양이 깨짐 -> 400
    @ExceptionHandler(HttpMessageNotReadableException.class)   // 요청 본문을 읽지 못했을 때 던지는 예외
    public ResponseEntity<ErrorResponse> handleNotReadable(HttpMessageNotReadableException e) {
        return ErrorResponse.of(CommonErrorCode.INVALID_INPUT);
    }

    // [B-3] 요청 칸이 빠졌거나 모양이 틀림 -> 400
    @ExceptionHandler({                                          // 중괄호로 묶으면 예외 여러 개를 한 메서드가 받음
            MissingServletRequestPartException.class,            // 파일 칸(@RequestPart)이 없음
            MissingServletRequestParameterException.class,       // 글자 칸(@RequestParam)이 없음
            MethodArgumentTypeMismatchException.class})          // 글자 → enum·숫자로 못 바꿈 (오타)
    public ResponseEntity<ErrorResponse> handleBadRequest(Exception e) {
        return ErrorResponse.of(CommonErrorCode.INVALID_INPUT);
    }

    // [413] 올린 파일이 너무 큼 -> 413
    @ExceptionHandler(MaxUploadSizeExceededException.class)     // 설정한 업로드 크기(5MB/6MB)를 넘음
    public ResponseEntity<ErrorResponse> handleTooBig(MaxUploadSizeExceededException e) {
        return ErrorResponse.of(CommonErrorCode.FILE_TOO_BIG);
    }
}
