-- PHASE 03-01 foundation, not a drawdown/repayment or activation workflow.
DO $$
BEGIN
    IF current_database() <> 'fink_credit_dev' OR current_user <> 'fink_credit_migrator'
       OR host(inet_server_addr()) <> '127.0.0.1' OR inet_server_port() <> 15432
       OR NOT EXISTS (SELECT 1 FROM credit_guard.environment_marker
                       WHERE singleton AND project_code='credit-extension-dev-v1') THEN
        RAISE EXCEPTION 'CREDIT_DATABASE_IDENTITY_REJECTED';
    END IF;
END $$;

CREATE TABLE credit.loan_contract (
    contract_id uuid PRIMARY KEY,
    member_id uuid NOT NULL REFERENCES credit.test_member(member_id),
    principal_ledger_account_id uuid NOT NULL UNIQUE REFERENCES credit.ledger_account(ledger_account_id),
    -- Unconstrained NUMERIC plus integer checks reject fractions instead of silently rounding them.
    agreed_limit numeric NOT NULL CHECK (agreed_limit BETWEEN 500000 AND 30000000
        AND agreed_limit=trunc(agreed_limit) AND mod(agreed_limit,100000)=0),
    used_principal numeric NOT NULL DEFAULT 0 CHECK (used_principal >= 0
        AND used_principal=trunc(used_principal) AND used_principal <= agreed_limit),
    status varchar(24) NOT NULL CHECK (status IN ('AGREEMENT_PENDING','ACTIVE','CLOSED')),
    start_date date NOT NULL CHECK (isfinite(start_date)),
    maturity_date date NOT NULL CHECK (isfinite(maturity_date)),
    annual_rate numeric NOT NULL CHECK (annual_rate BETWEEN 0 AND 0.12 AND annual_rate=trunc(annual_rate,12)),
    payment_day integer NOT NULL CHECK (payment_day BETWEEN 1 AND 28),
    created_at timestamptz NOT NULL,
    updated_at timestamptz NOT NULL CHECK (updated_at >= created_at),
    version bigint NOT NULL DEFAULT 0 CHECK (version >= 0),
    CHECK (maturity_date=(start_date + interval '1 year')::date),
    CHECK (status='ACTIVE' OR used_principal=0)
);
CREATE UNIQUE INDEX uq_loan_contract_active_member ON credit.loan_contract(member_id) WHERE status='ACTIVE';
CREATE INDEX ix_loan_contract_member ON credit.loan_contract(member_id,contract_id);
CREATE INDEX ix_loan_contract_maturity ON credit.loan_contract(maturity_date) WHERE status='ACTIVE';

CREATE FUNCTION credit.protect_contract_account_definition() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF EXISTS (SELECT 1 FROM credit.loan_contract WHERE principal_ledger_account_id=OLD.ledger_account_id) THEN
        IF TG_OP='DELETE' THEN RAISE EXCEPTION 'CREDIT_CONTRACT_ACCOUNT_IMMUTABLE'; END IF;
        IF ROW(NEW.ledger_account_id,NEW.customer_account_id,NEW.code,NEW.account_class,NEW.normal_side,NEW.currency)
           IS DISTINCT FROM ROW(OLD.ledger_account_id,OLD.customer_account_id,OLD.code,OLD.account_class,OLD.normal_side,OLD.currency) THEN
            RAISE EXCEPTION 'CREDIT_CONTRACT_ACCOUNT_IMMUTABLE';
        END IF;
    END IF;
    IF TG_OP='DELETE' THEN RETURN OLD; ELSE RETURN NEW; END IF;
END $$;
CREATE TRIGGER tr_contract_account_definition BEFORE UPDATE OR DELETE ON credit.ledger_account
FOR EACH ROW EXECUTE FUNCTION credit.protect_contract_account_definition();

CREATE FUNCTION credit.protect_loan_contract() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP='DELETE' THEN RAISE EXCEPTION 'CREDIT_CONTRACT_DELETE_FORBIDDEN'; END IF;
    IF TG_OP='INSERT' THEN
        IF NEW.version <> 0 THEN RAISE EXCEPTION 'CREDIT_CONTRACT_INITIAL_VERSION'; END IF;
        -- A real write, not just a lock, detects stale snapshots competing with journal writes.
        UPDATE credit.ledger_account SET code=code WHERE ledger_account_id=NEW.principal_ledger_account_id;
        IF NOT EXISTS (SELECT 1 FROM credit.ledger_account WHERE ledger_account_id=NEW.principal_ledger_account_id
                       AND account_class='ASSET' AND normal_side='DEBIT' AND currency='KRW'
                       AND customer_account_id IS NULL) THEN
            RAISE EXCEPTION 'CREDIT_PRINCIPAL_ACCOUNT_REQUIRED';
        END IF;
    ELSE
        IF ROW(NEW.contract_id,NEW.member_id,NEW.principal_ledger_account_id,NEW.agreed_limit,
               NEW.start_date,NEW.maturity_date,NEW.annual_rate,NEW.payment_day,NEW.created_at)
           IS DISTINCT FROM ROW(OLD.contract_id,OLD.member_id,OLD.principal_ledger_account_id,OLD.agreed_limit,
               OLD.start_date,OLD.maturity_date,OLD.annual_rate,OLD.payment_day,OLD.created_at) THEN
            RAISE EXCEPTION 'CREDIT_CONTRACT_TERMS_IMMUTABLE';
        END IF;
        IF NEW.used_principal IS DISTINCT FROM OLD.used_principal THEN
            RAISE EXCEPTION 'CREDIT_PRINCIPAL_ENGINE_NOT_IMPLEMENTED';
        END IF;
        IF NEW.version <> OLD.version+1 OR NEW.updated_at < OLD.updated_at THEN
            RAISE EXCEPTION 'CREDIT_CONTRACT_VERSION_CONFLICT';
        END IF;
        IF NEW.status <> OLD.status AND NOT (
            (OLD.status='AGREEMENT_PENDING' AND NEW.status='ACTIVE') OR
            (OLD.status='ACTIVE' AND NEW.status='CLOSED')) THEN
            RAISE EXCEPTION 'CREDIT_INVALID_CONTRACT_TRANSITION';
        END IF;
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER tr_loan_contract_guard BEFORE INSERT OR UPDATE OR DELETE ON credit.loan_contract
FOR EACH ROW EXECUTE FUNCTION credit.protect_loan_contract();

CREATE FUNCTION credit.check_contract_principal_balance() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE balance numeric;
BEGIN
    SELECT coalesce(sum(l.debit-l.credit),0) INTO balance
      FROM credit.journal_line l JOIN credit.journal j USING(journal_id)
     WHERE l.ledger_account_id=NEW.principal_ledger_account_id AND j.status='POSTED';
    IF balance <> NEW.used_principal THEN RAISE EXCEPTION 'CREDIT_PRINCIPAL_LEDGER_MISMATCH'; END IF;
    RETURN NULL;
END $$;
CREATE CONSTRAINT TRIGGER ct_contract_principal_balance AFTER INSERT OR UPDATE ON credit.loan_contract
DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION credit.check_contract_principal_balance();

-- Until the financial engine is approved, linked principal accounts cannot be posted to.
-- Existing, unlinked V001/V002 test journals keep their previous behavior.
CREATE FUNCTION credit.guard_principal_posting() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE account_id uuid;
BEGIN
    IF TG_TABLE_NAME='journal' THEN
        FOR account_id IN SELECT DISTINCT ledger_account_id FROM credit.journal_line
                          WHERE journal_id=NEW.journal_id ORDER BY ledger_account_id LOOP
            UPDATE credit.ledger_account SET code=code WHERE ledger_account_id=account_id;
            IF EXISTS (SELECT 1 FROM credit.loan_contract WHERE principal_ledger_account_id=account_id) THEN
                RAISE EXCEPTION 'CREDIT_PRINCIPAL_ENGINE_NOT_IMPLEMENTED';
            END IF;
        END LOOP;
    ELSE
        FOR account_id IN SELECT DISTINCT x FROM unnest(ARRAY[
            CASE WHEN TG_OP <> 'DELETE' THEN NEW.ledger_account_id END,
            CASE WHEN TG_OP <> 'INSERT' THEN OLD.ledger_account_id END]) x WHERE x IS NOT NULL ORDER BY x LOOP
            UPDATE credit.ledger_account SET code=code WHERE ledger_account_id=account_id;
            IF EXISTS (SELECT 1 FROM credit.loan_contract WHERE principal_ledger_account_id=account_id) THEN
                RAISE EXCEPTION 'CREDIT_PRINCIPAL_ENGINE_NOT_IMPLEMENTED';
            END IF;
        END LOOP;
    END IF;
    IF TG_OP='DELETE' THEN RETURN OLD; ELSE RETURN NEW; END IF;
END $$;
CREATE TRIGGER tr_phase03_principal_posting BEFORE UPDATE OF status ON credit.journal
FOR EACH ROW WHEN (NEW.status='POSTED') EXECUTE FUNCTION credit.guard_principal_posting();
-- Run after V002's parent-journal guard to preserve journal -> account lock order.
CREATE TRIGGER zz_phase03_principal_lines BEFORE INSERT OR UPDATE OR DELETE ON credit.journal_line
FOR EACH ROW EXECUTE FUNCTION credit.guard_principal_posting();

REVOKE ALL ON credit.loan_contract FROM PUBLIC;
REVOKE DELETE,TRUNCATE,REFERENCES,TRIGGER ON credit.loan_contract FROM fink_credit_app;
GRANT SELECT,INSERT,UPDATE ON credit.loan_contract TO fink_credit_app;
