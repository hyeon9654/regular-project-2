package credit.contract.domain;

/** Lifecycle only: delinquency and FDS are independent observations. */
public enum ContractStatus {
    AGREEMENT_PENDING, ACTIVE, CLOSED;

    public boolean canTransitionTo(ContractStatus target) {
        return target != null && ((this == AGREEMENT_PENDING && target == ACTIVE)
                || (this == ACTIVE && target == CLOSED));
    }
}
