package external.transfer;

import external.common.exception.ErrorCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

// Service와 Entity가 BusinessException에 담는 오류 목록이다.
// 공통 예외 처리기가 status를 HTTP 상태로 쓰고, 상수 이름과 message를 JSON으로 보낸다.
@Getter
@RequiredArgsConstructor
public enum TransferErrorCode implements ErrorCode {
    RECIPIENT_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "수신 계좌를 확인할 수 없습니다"),
    RECIPIENT_LOOKUP_LIMIT(HttpStatus.TOO_MANY_REQUESTS, "수신 계좌 조회 횟수를 초과했습니다"),
    ACCOUNT_PASSWORD_REQUIRED(HttpStatus.BAD_REQUEST, "4자리 계좌 비밀번호를 다시 입력하세요"),
    ACCOUNT_PASSWORD_MISMATCH(HttpStatus.FORBIDDEN, "계좌 비밀번호가 맞지 않습니다"),
    ACCOUNT_PASSWORD_LOCKED(HttpStatus.LOCKED, "계좌 비밀번호가 잠겼습니다"),
    ACCOUNT_AUTH_BUSY(HttpStatus.CONFLICT, "계좌 인증을 확인 중입니다"),
    ACCOUNT_AUTH_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "계좌 인증을 확인할 수 없습니다"),
    LEDGER_COPY_NOT_FOUND(HttpStatus.NOT_FOUND, "이 계좌의 원장 사본이 아직 없습니다"),
    BALANCE_COPY_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "사본 잔액을 현재 조회할 수 없습니다"),
    INVALID_REQUEST_NO(HttpStatus.BAD_REQUEST, "요청번호는 공백이 아닌 30자 이하 문자열이어야 합니다"),
    INVALID_ACCOUNT_ID(HttpStatus.BAD_REQUEST, "계좌 식별자는 양수여야 합니다"),
    INVALID_REQUEST_TYPE(HttpStatus.BAD_REQUEST, "입금, 출금, Fink 계좌 간 이체만 요청할 수 있습니다"),
    INVALID_TO_ACCOUNT_NO(HttpStatus.BAD_REQUEST, "받는 Fink 계좌번호는 이체에만 입력할 수 있습니다"),
    INVALID_AMOUNT(HttpStatus.BAD_REQUEST, "금액은 1원 이상 18자리 이하의 정수여야 합니다"),
    INVALID_PAGE(HttpStatus.BAD_REQUEST, "페이지는 0 이상, 조회 개수는 1부터 100까지여야 합니다"),
    INVALID_HISTORY_TYPE(HttpStatus.BAD_REQUEST, "거래내역 유형은 전체, 입금, 출금, 이체입금, 이체출금 중 하나여야 합니다"),
    INVALID_TRANSACTION_NO(HttpStatus.BAD_REQUEST, "거래번호는 공백이 아닌 30자 이하 문자열이어야 합니다"),
    // 타인의 계좌/요청과 없는 계좌/요청을 같은 오류로 처리해 존재 여부를 숨긴다.
    RESOURCE_NOT_FOUND(HttpStatus.NOT_FOUND, "조회할 입출금 요청 또는 계좌를 찾을 수 없습니다"),
    // 같은 요청번호에 다른 원본을 보내거나 승인 참조를 재사용한 경우다.
    REQUEST_CONFLICT(HttpStatus.CONFLICT, "요청번호와 원래 거래 내용을 확인하세요"),
    LEDGER_INVALID_INPUT(HttpStatus.BAD_REQUEST, "원장 거래 요청을 확인하세요"),
    INSUFFICIENT_FUNDS(HttpStatus.CONFLICT, "잔액이 부족합니다"),
    WITHDRAWAL_RESTRICTED(HttpStatus.CONFLICT, "출금이 제한된 계좌입니다"),
    TRANSFER_RESTRICTED(HttpStatus.CONFLICT, "이체가 제한된 계좌입니다"),
    INVALID_BALANCE(HttpStatus.CONFLICT, "거래 후 잔액이 원장 범위를 초과합니다"),
    DEPOSIT_NOT_APPROVED(HttpStatus.FORBIDDEN, "입금 승인 정보를 확인하세요"),
    FDS_PENDING(HttpStatus.SERVICE_UNAVAILABLE, "거래 사전 검사가 끝나지 않아 보류되었습니다"),
    FDS_HELD(HttpStatus.CONFLICT, "검토가 필요한 거래로 확인되어 거래가 보류되었습니다"),
    FDS_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "거래 사전 검사 결과를 확인할 수 없어 보류되었습니다"),
    RESULT_UNCONFIRMED(HttpStatus.SERVICE_UNAVAILABLE, "거래 결과를 확인하려면 같은 요청번호와 내용으로 다시 요청하세요"),
    // 은행에 보내기 전(계좌 비밀번호 확인 전)에 끝낸 요청이다. 원장에는 기록이 없고 돈은 움직이지 않았다.
    AUTH_WAIT_CANCELLED(HttpStatus.CONFLICT, "취소한 요청입니다. 돈은 움직이지 않았습니다"),
    AUTH_WAIT_EXPIRED(HttpStatus.CONFLICT, "비밀번호 확인이 끝나지 않은 채 시간이 지나 종료된 요청입니다. 돈은 움직이지 않았습니다"),
    CANCEL_NOT_ALLOWED(HttpStatus.CONFLICT, "이미 은행에 보냈거나 확인 중인 요청이라 취소할 수 없습니다. 거래 결과를 확인해 주세요"),
    RESTRICTION_BUSY(HttpStatus.SERVICE_UNAVAILABLE, "계좌 제한 상태가 변경 중입니다"),
    LEDGER_COPY_MISMATCH(HttpStatus.SERVICE_UNAVAILABLE, "원장 사본의 불일치로 거래 결과를 확인 중입니다"),
    TRANSFER_STORE_NOT_READY(HttpStatus.SERVICE_UNAVAILABLE, "거래 요청 저장소의 준비 상태를 확인하세요"),
    HISTORY_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "거래내역을 현재 조회할 수 없습니다"),
    CORE_NOT_CONNECTED(HttpStatus.SERVICE_UNAVAILABLE, "원장 서버 연동 전이므로 입출금 요청을 접수할 수 없습니다");

    private final HttpStatus status;
    private final String message;
}
