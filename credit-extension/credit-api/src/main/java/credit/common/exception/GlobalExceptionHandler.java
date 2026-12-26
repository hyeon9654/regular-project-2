package credit.common.exception;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

@RestControllerAdvice
public class GlobalExceptionHandler {
    @ExceptionHandler(credit.workflow.WorkflowFailure.class)
    ResponseEntity<ErrorResponse> workflow(credit.workflow.WorkflowFailure error) {
        LOG.info("credit_workflow_response code={} requestId={}",error.code(),org.slf4j.MDC.get("requestId"));
        return ResponseEntity.status(error.status()).body(new ErrorResponse(error.code(),error.getMessage()));
    }
    private static final org.slf4j.Logger LOG=org.slf4j.LoggerFactory.getLogger(GlobalExceptionHandler.class);
    @ExceptionHandler(credit.drawdown.domain.DrawdownViolation.class)
    ResponseEntity<ErrorResponse> drawdown(credit.drawdown.domain.DrawdownViolation error) {
        LOG.info("credit_drawdown_response code={} requestId={}",error.code(),org.slf4j.MDC.get("requestId"));
        int status = switch(error.error()) {
            case INVALID_DRAWDOWN_AMOUNT, INVALID_REPAYMENT_AMOUNT, INVALID_IDEMPOTENCY_KEY -> 400;
            case UNVERIFIED_EXECUTION_CONTEXT -> 401;
            case CONTRACT_OWNER_MISMATCH -> 403;
            case CONTRACT_NOT_FOUND -> 404;
            case IDEMPOTENCY_CONFLICT -> 409;
            case LEDGER_INTEGRITY_FAILURE, TRANSACTION_REQUIRED,
                    TRANSACTION_TEMPORARILY_FAILED, TRANSACTION_OUTCOME_UNKNOWN -> 503;
            default -> 422;
        };
        return ResponseEntity.status(status).body(new ErrorResponse(error.code(),error.getMessage()));
    }

    @ExceptionHandler({MethodArgumentNotValidException.class, HttpMessageNotReadableException.class,
            org.springframework.web.bind.MissingRequestHeaderException.class,
            MethodArgumentTypeMismatchException.class})
    ResponseEntity<ErrorResponse> invalid(Exception ignored) {
        return ResponseEntity.badRequest().body(new ErrorResponse("INVALID_INPUT", "요청 값을 확인하세요."));
    }

    @ExceptionHandler(NoResourceFoundException.class)
    ResponseEntity<ErrorResponse> missing(NoResourceFoundException ignored) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(new ErrorResponse("NOT_FOUND", "요청 경로가 없습니다."));
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ErrorResponse> unexpected(Exception ignored) {
        // Raw exceptions may contain SQL/credentials; do not log or return their text.
        return ResponseEntity.internalServerError().body(new ErrorResponse("INTERNAL_ERROR", "요청을 처리하지 못했습니다."));
    }
}
