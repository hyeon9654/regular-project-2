package internal.ledger;

import internal.common.exception.ErrorCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

// Controller가 업무 거절과 결과 미확정을 HTTP 상태 및 코드로 구분할 때 사용한다.
@Getter                                         // getStatus(), getMessage()를 만들어 줌 → ErrorCode 약속을 채움
@RequiredArgsConstructor
enum LedgerErrorCode implements ErrorCode {     // implements ErrorCode: 공통 에러 코드 약속을 지킨다고 밝힘 (큐 실패 답에 담기려고)
    ACCOUNT_PASSWORD_REQUIRED(HttpStatus.BAD_REQUEST, "4자리 계좌 비밀번호를 다시 입력하세요"),
    ACCOUNT_PASSWORD_MISMATCH(HttpStatus.FORBIDDEN, "계좌 비밀번호가 맞지 않습니다"),
    ACCOUNT_PASSWORD_LOCKED(HttpStatus.LOCKED, "계좌 비밀번호가 잠겼습니다"),
    ACCOUNT_AUTH_BUSY(HttpStatus.CONFLICT, "계좌 인증을 확인 중입니다"),
    ACCOUNT_AUTH_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "계좌 인증을 확인할 수 없습니다"),
    INVALID_INPUT(HttpStatus.BAD_REQUEST, "요청 항목과 입출금 금액을 확인하세요"),
    UNTRUSTED_CALLER(HttpStatus.FORBIDDEN, "허용된 서버 호출이 아닙니다"),
    NOT_FOUND(HttpStatus.NOT_FOUND, "조회할 계좌 또는 거래를 찾을 수 없습니다"),
    DEPOSIT_NOT_APPROVED(HttpStatus.FORBIDDEN, "입금 출처 또는 승인 정보를 확인할 수 없습니다"),
    WITHDRAWAL_RESTRICTED(HttpStatus.CONFLICT, "출금이 제한된 계좌입니다"),
    TRANSFER_RESTRICTED(HttpStatus.CONFLICT, "이 계좌에서 이체할 수 없습니다"),
    INSUFFICIENT_FUNDS(HttpStatus.CONFLICT, "출금에 필요한 잔액이 부족합니다"),
    INVALID_BALANCE(HttpStatus.CONFLICT, "거래 후 잔액이 원장 허용 범위를 벗어납니다"),
    REQUEST_CONFLICT(HttpStatus.CONFLICT, "이미 사용된 요청번호 또는 입금 승인 참조번호입니다"),
    LEDGER_NOT_READY(HttpStatus.SERVICE_UNAVAILABLE, "원장 연동 준비가 완료되지 않았습니다"),
    LEDGER_RETRY(HttpStatus.SERVICE_UNAVAILABLE, "같은 요청번호로 다시 시도하세요"),
    RESTRICTION_BUSY(HttpStatus.SERVICE_UNAVAILABLE, "계좌 제한 상태가 변경 중입니다");

    private final HttpStatus status;
    private final String message;
}
