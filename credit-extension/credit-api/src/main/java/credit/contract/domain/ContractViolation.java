package credit.contract.domain;

/** Contains a stable code, never SQL or customer/connection details. */
public final class ContractViolation extends RuntimeException {
    private final String code;

    public ContractViolation(String code) {
        super(code);
        this.code = code;
    }

    public String code() { return code; }
}
