package credit.drawdown.domain;

public enum DrawdownError {
    CLOSING("계약 종료 정산 중에는 인출할 수 없습니다."),
    DELINQUENT("미납 채무로 추가 인출이 제한됩니다."),
    BILLING_BLOCKED("누락된 이자와 청구 처리가 필요합니다."),
    BILLING_REVIEW_REQUIRED("지연 청구의 직원 검토가 필요합니다."),
    INVALID_REPAYMENT_AMOUNT("상환 금액을 확인하세요."),
    EXCEEDS_PRINCIPAL("상환액이 사용 원금을 초과합니다."),
    INSUFFICIENT_CASH("상환 재원 잔액이 부족합니다."),
    REPAYMENT_CLEARANCE_REQUIRED("원금 전용 상환 및 재원 확인이 필요합니다."),
    PRIORITY_DEBT_PRESENT("우선 충당 채무가 있어 일반 상환 동의가 필요합니다."),
    CONTRACT_NOT_FOUND("계약을 찾을 수 없습니다."),
    CONTRACT_OWNER_MISMATCH("계약 소유 관계를 확인할 수 없습니다."),
    CONTRACT_NOT_ACTIVE("사용 가능한 계약 상태가 아닙니다."),
    OUTSIDE_CONTRACT_TERM("계약 사용 기간이 아닙니다."),
    ELIGIBILITY_RESTRICTED("추가 인출이 제한되어 있습니다."),
    ELIGIBILITY_UNKNOWN("제한 정보를 확인할 수 없습니다."),
    ELIGIBILITY_EXPIRED("제한 정보를 다시 확인해야 합니다."),
    INVALID_DRAWDOWN_AMOUNT("인출 금액을 확인하세요."),
    INVALID_IDEMPOTENCY_KEY("요청 식별자를 확인하세요."),
    INSUFFICIENT_CREDIT_LIMIT("가용 한도가 부족합니다."),
    IDEMPOTENCY_CONFLICT("같은 요청 식별자의 내용이 다릅니다."),
    INVALID_PAYOUT_ACCOUNT("지급 계좌를 확인할 수 없습니다."),
    LEDGER_INTEGRITY_FAILURE("금융 기록을 확인해야 합니다."),
    UNVERIFIED_EXECUTION_CONTEXT("검증된 실행 주체가 필요합니다."),
    TRANSACTION_REQUIRED("트랜잭션 실행이 필요합니다."),
    TRANSACTION_TEMPORARILY_FAILED("거래를 처리하지 못했습니다. 같은 요청 식별자로 다시 확인하세요."),
    TRANSACTION_OUTCOME_UNKNOWN("거래 결과를 확인할 수 없습니다. 같은 요청 식별자로 다시 확인하세요.");

    private final String message;
    DrawdownError(String message) { this.message = message; }
    public String message() { return message; }
}
