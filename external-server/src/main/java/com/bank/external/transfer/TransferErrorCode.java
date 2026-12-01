package com.bank.external.transfer;

import com.bank.external.common.exception.ErrorCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

@Getter
@RequiredArgsConstructor
public enum TransferErrorCode implements ErrorCode {
    INVALID_REQUEST_NO(HttpStatus.BAD_REQUEST, "요청번호는 공백이 아닌 30자 이하 문자열이어야 합니다"),
    INVALID_ACCOUNT_ID(HttpStatus.BAD_REQUEST, "계좌 식별자는 양수여야 합니다"),
    INVALID_REQUEST_TYPE(HttpStatus.BAD_REQUEST, "입금과 출금만 요청할 수 있습니다"),
    INVALID_AMOUNT(HttpStatus.BAD_REQUEST, "금액은 1원 이상 18자리 이하의 정수여야 합니다"),
    INVALID_PAGE(HttpStatus.BAD_REQUEST, "페이지는 0 이상, 조회 개수는 1부터 100까지여야 합니다"),
    // 타인의 계좌/요청과 없는 계좌/요청을 같은 오류로 처리해 존재 여부를 숨긴다.
    RESOURCE_NOT_FOUND(HttpStatus.NOT_FOUND, "조회할 입출금 요청 또는 계좌를 찾을 수 없습니다"),
    CORE_NOT_CONNECTED(HttpStatus.SERVICE_UNAVAILABLE, "원장 서버 연동 전이므로 입출금 요청을 접수할 수 없습니다");

    private final HttpStatus status;
    private final String message;
}
