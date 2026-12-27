package credit.repayment.domain;

import credit.drawdown.domain.*;

import credit.contract.domain.ContractViolation;
import credit.contract.domain.Won;
import java.math.BigDecimal;
import java.util.UUID;

/** No member ID, account ID or caller-supplied eligibility flag. Amount is normalized integer KRW. */
public record RepaymentRequest(UUID contractId, BigDecimal amount, String idempotencyKey) {
    public RepaymentRequest {
        if (contractId==null) throw new DrawdownViolation(DrawdownError.CONTRACT_NOT_FOUND);
        try { amount=Won.nonNegative(amount); }
        catch (ContractViolation ignored) { throw new DrawdownViolation(DrawdownError.INVALID_REPAYMENT_AMOUNT); }
        if (amount.signum()<=0) throw new DrawdownViolation(DrawdownError.INVALID_REPAYMENT_AMOUNT);
        // Transport representation, not a financial minimum or rounding policy. Keys are case-sensitive.
        if (idempotencyKey==null || !idempotencyKey.matches("[A-Za-z0-9._:-]{1,128}"))
            throw new DrawdownViolation(DrawdownError.INVALID_IDEMPOTENCY_KEY);
    }
}
