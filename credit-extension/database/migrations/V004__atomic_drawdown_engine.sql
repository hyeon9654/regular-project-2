-- Only the dedicated educational credit DB. V001/V002/V003 remain immutable.
DO $$ BEGIN
    IF current_database()<>'fink_credit_dev' OR current_user<>'fink_credit_migrator'
       OR host(inet_server_addr())<>'127.0.0.1' OR inet_server_port()<>15432
       OR NOT EXISTS (SELECT 1 FROM credit_guard.environment_marker WHERE singleton AND project_code='credit-extension-dev-v1') THEN
        RAISE EXCEPTION 'CREDIT_DATABASE_IDENTITY_REJECTED';
    END IF;
END $$;

-- No general runtime producer is installed. Only privileged test fixtures can write observations.
CREATE TABLE credit.drawdown_eligibility (
    member_id uuid PRIMARY KEY REFERENCES credit.test_member(member_id),
    fds varchar(12) NOT NULL CHECK(fds IN ('CLEAR','RESTRICTED','UNKNOWN')),
    frozen varchar(12) NOT NULL CHECK(frozen IN ('CLEAR','RESTRICTED','UNKNOWN')),
    explanation varchar(12) NOT NULL CHECK(explanation IN ('CLEAR','RESTRICTED','UNKNOWN')),
    delinquency varchar(12) NOT NULL CHECK(delinquency IN ('CLEAR','RESTRICTED','UNKNOWN')),
    confirmed boolean NOT NULL,
    observed_at timestamptz NOT NULL,
    source_kind text NOT NULL CHECK(source_kind='TEST_FIXTURE')
);
CREATE TABLE credit.contract_payout (
    contract_id uuid PRIMARY KEY REFERENCES credit.loan_contract(contract_id),
    customer_account_id uuid NOT NULL REFERENCES credit.customer_account(account_id),
    deposit_ledger_account_id uuid NOT NULL REFERENCES credit.ledger_account(ledger_account_id)
);
CREATE INDEX ix_contract_payout_customer ON credit.contract_payout(customer_account_id);
CREATE INDEX ix_contract_payout_ledger ON credit.contract_payout(deposit_ledger_account_id);

CREATE TABLE credit.drawdown_operation (
    operation_id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    member_id uuid NOT NULL REFERENCES credit.test_member(member_id),
    -- Deferred FK avoids taking a contract KEY SHARE lock before the explicit FOR UPDATE lock.
    contract_id uuid NOT NULL REFERENCES credit.loan_contract(contract_id) DEFERRABLE INITIALLY DEFERRED,
    operation_kind text NOT NULL DEFAULT 'DRAWDOWN' CHECK(operation_kind='DRAWDOWN'),
    idempotency_key text NOT NULL CHECK(idempotency_key ~ '^[A-Za-z0-9._:-]{1,128}$'),
    amount numeric NOT NULL CHECK(amount>0 AND amount=trunc(amount) AND amount NOT IN ('NaN'::numeric,'Infinity'::numeric)),
    status text NOT NULL CHECK(status IN ('PENDING','EXECUTING','SUCCEEDED')),
    transaction_id xid8 NOT NULL DEFAULT pg_current_xact_id(),
    created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    journal_id uuid UNIQUE REFERENCES credit.journal(journal_id) DEFERRABLE INITIALLY DEFERRED,
    payout_account_id uuid REFERENCES credit.customer_account(account_id),
    principal_ledger_account_id uuid REFERENCES credit.ledger_account(ledger_account_id),
    deposit_ledger_account_id uuid REFERENCES credit.ledger_account(ledger_account_id),
    principal_before numeric,
    principal_after numeric,
    available_after numeric,
    deposit_balance_after numeric,
    contract_version_before bigint,
    contract_version_after bigint,
    executed_at timestamptz,
    UNIQUE(member_id,operation_kind,idempotency_key),
    CHECK(status<>'SUCCEEDED' OR (journal_id IS NOT NULL AND payout_account_id IS NOT NULL
        AND principal_ledger_account_id IS NOT NULL AND deposit_ledger_account_id IS NOT NULL
        AND principal_before IS NOT NULL AND principal_after IS NOT NULL AND available_after IS NOT NULL
        AND deposit_balance_after IS NOT NULL AND contract_version_before IS NOT NULL
        AND contract_version_after IS NOT NULL AND executed_at IS NOT NULL
        AND principal_before>=0 AND principal_after=principal_before+amount AND available_after>=0
        AND contract_version_after=contract_version_before+1))
);
CREATE INDEX ix_drawdown_contract ON credit.drawdown_operation(contract_id,executed_at);

CREATE FUNCTION credit.guard_payout_binding() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP<>'INSERT' THEN RAISE EXCEPTION 'CREDIT_PAYOUT_BINDING_IMMUTABLE'; END IF;
    IF NOT EXISTS (SELECT 1 FROM credit.loan_contract c
        JOIN credit.customer_account a ON a.member_id=c.member_id
        JOIN credit.ledger_account l ON l.customer_account_id=a.account_id
        WHERE c.contract_id=NEW.contract_id AND a.account_id=NEW.customer_account_id
          AND l.ledger_account_id=NEW.deposit_ledger_account_id AND a.account_kind='CASH'
          AND a.currency='KRW' AND l.currency='KRW' AND l.account_class='LIABILITY' AND l.normal_side='CREDIT') THEN
        RAISE EXCEPTION 'CREDIT_INVALID_PAYOUT_ACCOUNT';
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER tr_payout_binding BEFORE INSERT OR UPDATE OR DELETE ON credit.contract_payout
FOR EACH ROW EXECUTE FUNCTION credit.guard_payout_binding();

CREATE FUNCTION credit.guard_payout_customer() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF EXISTS(SELECT 1 FROM credit.contract_payout WHERE customer_account_id=OLD.account_id) THEN
        IF TG_OP='DELETE' THEN RAISE EXCEPTION 'CREDIT_PAYOUT_BINDING_IMMUTABLE'; END IF;
        IF ROW(NEW.account_id,NEW.member_id,NEW.account_no,NEW.account_kind,NEW.currency)
           IS DISTINCT FROM ROW(OLD.account_id,OLD.member_id,OLD.account_no,OLD.account_kind,OLD.currency) THEN
            RAISE EXCEPTION 'CREDIT_PAYOUT_BINDING_IMMUTABLE';
        END IF;
    END IF;
    IF TG_OP='DELETE' THEN RETURN OLD; ELSE RETURN NEW; END IF;
END $$;
CREATE TRIGGER tr_payout_customer BEFORE UPDATE OR DELETE ON credit.customer_account
FOR EACH ROW EXECUTE FUNCTION credit.guard_payout_customer();

CREATE OR REPLACE FUNCTION credit.protect_contract_account_definition() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF EXISTS(SELECT 1 FROM credit.loan_contract WHERE principal_ledger_account_id=OLD.ledger_account_id)
       OR EXISTS(SELECT 1 FROM credit.contract_payout WHERE deposit_ledger_account_id=OLD.ledger_account_id) THEN
        IF TG_OP='DELETE' THEN RAISE EXCEPTION 'CREDIT_CONTRACT_ACCOUNT_IMMUTABLE'; END IF;
        IF ROW(NEW.ledger_account_id,NEW.customer_account_id,NEW.code,NEW.account_class,NEW.normal_side,NEW.currency)
           IS DISTINCT FROM ROW(OLD.ledger_account_id,OLD.customer_account_id,OLD.code,OLD.account_class,OLD.normal_side,OLD.currency) THEN
            RAISE EXCEPTION 'CREDIT_CONTRACT_ACCOUNT_IMMUTABLE';
        END IF;
    END IF;
    IF TG_OP='DELETE' THEN RETURN OLD; ELSE RETURN NEW; END IF;
END $$;

CREATE FUNCTION credit.guard_drawdown_operation() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP='DELETE' THEN RAISE EXCEPTION 'CREDIT_DRAWDOWN_RESULT_IMMUTABLE'; END IF;
    IF current_user<>'fink_credit_migrator' OR NEW.transaction_id<>pg_current_xact_id() THEN
        RAISE EXCEPTION 'CREDIT_DRAWDOWN_WRITE_FORBIDDEN';
    END IF;
    IF TG_OP='INSERT' THEN
        IF NEW.status<>'PENDING' THEN RAISE EXCEPTION 'CREDIT_DRAWDOWN_WRITE_FORBIDDEN'; END IF;
    ELSE
        IF OLD.status='SUCCEEDED' OR ROW(NEW.operation_id,NEW.member_id,NEW.contract_id,NEW.operation_kind,
            NEW.idempotency_key,NEW.amount,NEW.transaction_id,NEW.created_at)
            IS DISTINCT FROM ROW(OLD.operation_id,OLD.member_id,OLD.contract_id,OLD.operation_kind,
            OLD.idempotency_key,OLD.amount,OLD.transaction_id,OLD.created_at) THEN
            RAISE EXCEPTION 'CREDIT_DRAWDOWN_RESULT_IMMUTABLE';
        END IF;
        IF NOT ((OLD.status='PENDING' AND NEW.status='EXECUTING') OR
                (OLD.status='EXECUTING' AND NEW.status='SUCCEEDED')) THEN
            RAISE EXCEPTION 'CREDIT_DRAWDOWN_WRITE_FORBIDDEN';
        END IF;
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER tr_drawdown_operation BEFORE INSERT OR UPDATE OR DELETE ON credit.drawdown_operation
FOR EACH ROW EXECUTE FUNCTION credit.guard_drawdown_operation();

CREATE OR REPLACE FUNCTION credit.protect_loan_contract() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP='DELETE' THEN RAISE EXCEPTION 'CREDIT_CONTRACT_DELETE_FORBIDDEN'; END IF;
    IF TG_OP='INSERT' THEN
        IF NEW.version<>0 THEN RAISE EXCEPTION 'CREDIT_CONTRACT_INITIAL_VERSION'; END IF;
        UPDATE credit.ledger_account SET code=code WHERE ledger_account_id=NEW.principal_ledger_account_id;
        IF NOT EXISTS(SELECT 1 FROM credit.ledger_account WHERE ledger_account_id=NEW.principal_ledger_account_id
            AND account_class='ASSET' AND normal_side='DEBIT' AND currency='KRW' AND customer_account_id IS NULL) THEN
            RAISE EXCEPTION 'CREDIT_PRINCIPAL_ACCOUNT_REQUIRED';
        END IF;
    ELSE
        IF ROW(NEW.contract_id,NEW.member_id,NEW.principal_ledger_account_id,NEW.agreed_limit,
               NEW.start_date,NEW.maturity_date,NEW.annual_rate,NEW.payment_day,NEW.created_at)
           IS DISTINCT FROM ROW(OLD.contract_id,OLD.member_id,OLD.principal_ledger_account_id,OLD.agreed_limit,
               OLD.start_date,OLD.maturity_date,OLD.annual_rate,OLD.payment_day,OLD.created_at) THEN
            RAISE EXCEPTION 'CREDIT_CONTRACT_TERMS_IMMUTABLE';
        END IF;
        IF NEW.version<>OLD.version+1 OR NEW.updated_at<OLD.updated_at THEN
            RAISE EXCEPTION 'CREDIT_CONTRACT_VERSION_CONFLICT';
        END IF;
        IF NEW.used_principal IS DISTINCT FROM OLD.used_principal AND NOT (
            current_user='fink_credit_migrator' AND NEW.status=OLD.status AND EXISTS(
                SELECT 1 FROM credit.drawdown_operation o WHERE o.contract_id=OLD.contract_id
                  AND o.transaction_id=pg_current_xact_id() AND o.status='EXECUTING'
                  AND o.principal_before=OLD.used_principal AND o.principal_after=NEW.used_principal
                  AND o.principal_after=o.principal_before+o.amount
                  AND o.contract_version_before=OLD.version AND o.contract_version_after=NEW.version)) THEN
            RAISE EXCEPTION 'CREDIT_PRINCIPAL_ENGINE_NOT_IMPLEMENTED';
        END IF;
        IF NEW.status<>OLD.status AND NOT((OLD.status='AGREEMENT_PENDING' AND NEW.status='ACTIVE')
            OR (OLD.status='ACTIVE' AND NEW.status='CLOSED')) THEN
            RAISE EXCEPTION 'CREDIT_INVALID_CONTRACT_TRANSITION';
        END IF;
    END IF;
    RETURN NEW;
END $$;

-- Validate the final row, rather than an intermediate NEW snapshot (multiple draws in one TX).
CREATE OR REPLACE FUNCTION credit.check_contract_principal_balance() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE c credit.loan_contract%ROWTYPE; balance numeric;
BEGIN
    SELECT * INTO c FROM credit.loan_contract WHERE contract_id=NEW.contract_id;
    SELECT coalesce(sum(l.debit-l.credit),0) INTO balance FROM credit.journal_line l
        JOIN credit.journal j USING(journal_id) WHERE l.ledger_account_id=c.principal_ledger_account_id AND j.status='POSTED';
    IF balance<>c.used_principal THEN RAISE EXCEPTION 'CREDIT_PRINCIPAL_LEDGER_MISMATCH'; END IF;
    RETURN NULL;
END $$;

CREATE FUNCTION credit.assert_drawdown_journal(jid uuid) RETURNS void LANGUAGE plpgsql AS $$
BEGIN
    IF current_user<>'fink_credit_migrator' OR NOT EXISTS(
        SELECT 1 FROM credit.drawdown_operation o JOIN credit.journal j ON j.journal_id=o.journal_id
        WHERE o.journal_id=jid AND o.transaction_id=pg_current_xact_id() AND o.status='EXECUTING'
          AND j.operation_id=o.operation_id AND j.operation_leg='DRAWDOWN' AND j.event_type='CREDIT_DRAWDOWN') THEN
        RAISE EXCEPTION 'CREDIT_PRINCIPAL_ENGINE_NOT_IMPLEMENTED';
    END IF;
END $$;

CREATE OR REPLACE FUNCTION credit.guard_principal_posting() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE aid uuid; jid uuid;
BEGIN
    IF TG_TABLE_NAME='journal' THEN
        jid:=NEW.journal_id;
        FOR aid IN SELECT DISTINCT ledger_account_id FROM credit.journal_line WHERE journal_id=jid ORDER BY ledger_account_id LOOP
            IF EXISTS(SELECT 1 FROM credit.loan_contract WHERE principal_ledger_account_id=aid) THEN
                IF current_user<>'fink_credit_migrator' THEN RAISE EXCEPTION 'CREDIT_PRINCIPAL_ENGINE_NOT_IMPLEMENTED'; END IF;
                PERFORM credit.assert_drawdown_journal(jid);
            END IF;
            UPDATE credit.ledger_account SET code=code WHERE ledger_account_id=aid;
        END LOOP;
    ELSE
        IF TG_OP='DELETE' THEN jid:=OLD.journal_id; ELSE jid:=NEW.journal_id; END IF;
        FOR aid IN SELECT DISTINCT x FROM unnest(ARRAY[
            CASE WHEN TG_OP<>'DELETE' THEN NEW.ledger_account_id END,
            CASE WHEN TG_OP<>'INSERT' THEN OLD.ledger_account_id END]) x WHERE x IS NOT NULL ORDER BY x LOOP
            IF EXISTS(SELECT 1 FROM credit.loan_contract WHERE principal_ledger_account_id=aid) THEN
                IF current_user<>'fink_credit_migrator' THEN RAISE EXCEPTION 'CREDIT_PRINCIPAL_ENGINE_NOT_IMPLEMENTED'; END IF;
                PERFORM credit.assert_drawdown_journal(jid);
            END IF;
            UPDATE credit.ledger_account SET code=code WHERE ledger_account_id=aid;
        END LOOP;
    END IF;
    IF TG_OP='DELETE' THEN RETURN OLD; ELSE RETURN NEW; END IF;
END $$;

CREATE FUNCTION credit.guard_drawdown_journal() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE row_j credit.journal%ROWTYPE;
BEGIN
    IF TG_OP='DELETE' THEN row_j:=OLD; ELSE row_j:=NEW; END IF;
    IF row_j.event_type='CREDIT_DRAWDOWN' OR EXISTS(SELECT 1 FROM credit.drawdown_operation WHERE operation_id=row_j.operation_id) THEN
        IF current_user<>'fink_credit_migrator' OR TG_OP='DELETE' OR NOT EXISTS(
            SELECT 1 FROM credit.drawdown_operation o WHERE o.operation_id=row_j.operation_id
              AND o.journal_id=row_j.journal_id AND o.status='EXECUTING' AND o.transaction_id=pg_current_xact_id()
              AND row_j.operation_leg='DRAWDOWN' AND row_j.event_type='CREDIT_DRAWDOWN' AND row_j.currency='KRW') THEN
            RAISE EXCEPTION 'CREDIT_DRAWDOWN_WRITE_FORBIDDEN';
        END IF;
    END IF;
    RETURN row_j;
END $$;
CREATE TRIGGER zz_drawdown_journal BEFORE INSERT OR UPDATE OR DELETE ON credit.journal
FOR EACH ROW EXECUTE FUNCTION credit.guard_drawdown_journal();

CREATE FUNCTION credit.validate_drawdown_result(oid uuid) RETURNS void LANGUAGE plpgsql AS $$
DECLARE o credit.drawdown_operation%ROWTYPE; c credit.loan_contract%ROWTYPE; j credit.journal%ROWTYPE; balance numeric;
BEGIN
    SELECT * INTO o FROM credit.drawdown_operation WHERE operation_id=oid;
    IF NOT FOUND OR o.status<>'SUCCEEDED' THEN RAISE EXCEPTION 'CREDIT_LEDGER_INTEGRITY_FAILURE'; END IF;
    SELECT * INTO c FROM credit.loan_contract WHERE contract_id=o.contract_id;
    SELECT * INTO j FROM credit.journal WHERE journal_id=o.journal_id;
    IF j.status IS DISTINCT FROM 'POSTED' OR j.operation_id<>o.operation_id OR j.operation_leg<>'DRAWDOWN'
       OR j.event_type<>'CREDIT_DRAWDOWN' OR c.member_id<>o.member_id
       OR c.principal_ledger_account_id<>o.principal_ledger_account_id
       OR o.principal_after<>o.principal_before+o.amount OR o.available_after<>c.agreed_limit-o.principal_after
       OR NOT EXISTS(SELECT 1 FROM credit.contract_payout p WHERE p.contract_id=c.contract_id
            AND p.customer_account_id=o.payout_account_id AND p.deposit_ledger_account_id=o.deposit_ledger_account_id)
       OR (SELECT count(*) FROM credit.journal_line WHERE journal_id=o.journal_id)<>2
       OR NOT EXISTS(SELECT 1 FROM credit.journal_line WHERE journal_id=o.journal_id AND line_no=1
            AND ledger_account_id=o.principal_ledger_account_id AND debit=o.amount AND credit=0)
       OR NOT EXISTS(SELECT 1 FROM credit.journal_line WHERE journal_id=o.journal_id AND line_no=2
            AND ledger_account_id=o.deposit_ledger_account_id AND credit=o.amount AND debit=0) THEN
        RAISE EXCEPTION 'CREDIT_LEDGER_INTEGRITY_FAILURE';
    END IF;
    SELECT coalesce(sum(l.debit-l.credit),0) INTO balance FROM credit.journal_line l JOIN credit.journal z USING(journal_id)
        WHERE l.ledger_account_id=c.principal_ledger_account_id AND z.status='POSTED';
    IF balance<>c.used_principal THEN RAISE EXCEPTION 'CREDIT_PRINCIPAL_LEDGER_MISMATCH'; END IF;
END $$;
CREATE FUNCTION credit.check_drawdown_result() RETURNS trigger LANGUAGE plpgsql SECURITY DEFINER
SET search_path=pg_catalog,credit,pg_temp AS $$
DECLARE oid uuid;
BEGIN
    IF TG_TABLE_NAME='drawdown_operation' THEN oid:=NEW.operation_id;
    ELSIF TG_TABLE_NAME='journal' THEN
        SELECT operation_id INTO oid FROM credit.drawdown_operation WHERE journal_id=NEW.journal_id;
        IF oid IS NULL AND NEW.event_type='CREDIT_DRAWDOWN' THEN RAISE EXCEPTION 'CREDIT_LEDGER_INTEGRITY_FAILURE'; END IF;
    ELSE
        SELECT operation_id INTO oid FROM credit.drawdown_operation
            WHERE journal_id=CASE WHEN TG_OP='DELETE' THEN OLD.journal_id ELSE NEW.journal_id END;
    END IF;
    IF oid IS NOT NULL THEN PERFORM credit.validate_drawdown_result(oid); END IF;
    RETURN NULL;
END $$;
CREATE CONSTRAINT TRIGGER ct_drawdown_result AFTER INSERT OR UPDATE ON credit.drawdown_operation
DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION credit.check_drawdown_result();
CREATE CONSTRAINT TRIGGER ct_drawdown_journal AFTER INSERT OR UPDATE ON credit.journal
DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION credit.check_drawdown_result();
CREATE CONSTRAINT TRIGGER ct_drawdown_lines AFTER INSERT OR UPDATE OR DELETE ON credit.journal_line
DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION credit.check_drawdown_result();

CREATE FUNCTION credit.reserve_drawdown(actor uuid, target uuid, requested numeric, request_key text)
RETURNS SETOF credit.drawdown_operation LANGUAGE plpgsql SECURITY DEFINER
SET search_path=pg_catalog,credit,pg_temp AS $$
DECLARE o credit.drawdown_operation%ROWTYPE;
BEGIN
    IF current_setting('transaction_isolation')<>'read committed' THEN RAISE EXCEPTION 'CREDIT_TRANSACTION_REQUIRED'; END IF;
    IF actor IS NULL OR NOT EXISTS(SELECT 1 FROM credit.test_member WHERE member_id=actor) THEN
        RAISE EXCEPTION 'CREDIT_UNVERIFIED_EXECUTION_CONTEXT';
    END IF;
    IF requested IS NULL OR requested<=0 OR requested<>trunc(requested) OR requested IN ('NaN'::numeric,'Infinity'::numeric) THEN
        RAISE EXCEPTION 'CREDIT_INVALID_DRAWDOWN_AMOUNT';
    END IF;
    IF request_key IS NULL OR request_key !~ '^[A-Za-z0-9._:-]{1,128}$' THEN RAISE EXCEPTION 'CREDIT_INVALID_IDEMPOTENCY_KEY'; END IF;
    INSERT INTO credit.drawdown_operation(member_id,contract_id,idempotency_key,amount,status)
        VALUES(actor,target,request_key,trunc(requested),'PENDING') ON CONFLICT(member_id,operation_kind,idempotency_key) DO NOTHING;
    SELECT * INTO o FROM credit.drawdown_operation WHERE member_id=actor AND operation_kind='DRAWDOWN'
        AND idempotency_key=request_key FOR UPDATE;
    IF o.contract_id IS DISTINCT FROM target OR o.amount<>requested THEN RAISE EXCEPTION 'CREDIT_IDEMPOTENCY_CONFLICT'; END IF;
    RETURN NEXT o;
END $$;

CREATE FUNCTION credit.execute_drawdown(oid uuid) RETURNS SETOF credit.drawdown_operation
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
DECLARE o credit.drawdown_operation%ROWTYPE; c credit.loan_contract%ROWTYPE;
        p credit.contract_payout%ROWTYPE; a credit.customer_account%ROWTYPE;
        e credit.drawdown_eligibility%ROWTYPE; t timestamptz; day date; balance numeric; deposit_balance numeric;
BEGIN
    IF current_setting('transaction_isolation')<>'read committed' THEN RAISE EXCEPTION 'CREDIT_TRANSACTION_REQUIRED'; END IF;
    SELECT * INTO o FROM credit.drawdown_operation WHERE operation_id=oid FOR UPDATE;
    IF NOT FOUND OR o.status<>'PENDING' OR o.transaction_id<>pg_current_xact_id() THEN
        RAISE EXCEPTION 'CREDIT_LEDGER_INTEGRITY_FAILURE';
    END IF;
    SELECT * INTO c FROM credit.loan_contract WHERE contract_id=o.contract_id FOR UPDATE;
    IF NOT FOUND THEN RAISE EXCEPTION 'CREDIT_CONTRACT_NOT_FOUND'; END IF;
    IF c.member_id<>o.member_id THEN RAISE EXCEPTION 'CREDIT_CONTRACT_OWNER_MISMATCH'; END IF;
    IF c.status<>'ACTIVE' THEN RAISE EXCEPTION 'CREDIT_CONTRACT_NOT_ACTIVE'; END IF;
    SELECT * INTO e FROM credit.drawdown_eligibility WHERE member_id=c.member_id FOR SHARE;
    SELECT * INTO p FROM credit.contract_payout WHERE contract_id=c.contract_id FOR SHARE;
    IF NOT FOUND THEN RAISE EXCEPTION 'CREDIT_INVALID_PAYOUT_ACCOUNT'; END IF;
    SELECT * INTO a FROM credit.customer_account WHERE account_id=p.customer_account_id FOR UPDATE;
    PERFORM ledger_account_id FROM credit.ledger_account WHERE ledger_account_id IN
        (c.principal_ledger_account_id,p.deposit_ledger_account_id) ORDER BY ledger_account_id FOR UPDATE;
    -- All waits above must finish before evaluating the current time and observation age.
    t:=clock_timestamp(); day:=(t AT TIME ZONE 'Asia/Seoul')::date;
    IF day<c.start_date OR day>=c.maturity_date THEN RAISE EXCEPTION 'CREDIT_OUTSIDE_CONTRACT_TERM'; END IF;
    IF e.member_id IS NULL OR NOT e.confirmed OR e.observed_at>t
       OR 'UNKNOWN' IN (e.fds,e.frozen,e.explanation,e.delinquency) THEN RAISE EXCEPTION 'CREDIT_ELIGIBILITY_UNKNOWN'; END IF;
    IF 'RESTRICTED' IN (e.fds,e.frozen,e.explanation,e.delinquency) THEN RAISE EXCEPTION 'CREDIT_ELIGIBILITY_RESTRICTED'; END IF;
    IF t-e.observed_at>=interval '60 seconds' THEN RAISE EXCEPTION 'CREDIT_ELIGIBILITY_EXPIRED'; END IF;
    IF a.member_id<>c.member_id OR a.account_kind<>'CASH' OR a.status<>'ACTIVE' OR a.currency<>'KRW'
       OR NOT EXISTS(SELECT 1 FROM credit.ledger_account WHERE ledger_account_id=c.principal_ledger_account_id
            AND account_class='ASSET' AND normal_side='DEBIT' AND currency='KRW' AND customer_account_id IS NULL)
       OR NOT EXISTS(SELECT 1 FROM credit.ledger_account WHERE ledger_account_id=p.deposit_ledger_account_id
            AND account_class='LIABILITY' AND normal_side='CREDIT' AND currency='KRW' AND customer_account_id=a.account_id) THEN
        RAISE EXCEPTION 'CREDIT_INVALID_PAYOUT_ACCOUNT';
    END IF;
    SELECT coalesce(sum(l.debit-l.credit),0) INTO balance FROM credit.journal_line l JOIN credit.journal j USING(journal_id)
        WHERE l.ledger_account_id=c.principal_ledger_account_id AND j.status='POSTED';
    IF balance<>c.used_principal THEN RAISE EXCEPTION 'CREDIT_LEDGER_INTEGRITY_FAILURE'; END IF;
    IF o.amount>c.agreed_limit-c.used_principal THEN RAISE EXCEPTION 'CREDIT_INSUFFICIENT_CREDIT_LIMIT'; END IF;
    UPDATE credit.drawdown_operation SET status='EXECUTING',journal_id=gen_random_uuid(),payout_account_id=a.account_id,
        principal_ledger_account_id=c.principal_ledger_account_id,deposit_ledger_account_id=p.deposit_ledger_account_id,
        principal_before=c.used_principal,principal_after=c.used_principal+amount,
        available_after=c.agreed_limit-c.used_principal-amount,
        contract_version_before=c.version,contract_version_after=c.version+1,executed_at=t
        WHERE operation_id=oid RETURNING * INTO o;
    INSERT INTO credit.journal(journal_id,operation_id,operation_leg,event_type,business_date,occurred_at)
        VALUES(o.journal_id,o.operation_id,'DRAWDOWN','CREDIT_DRAWDOWN',day,t);
    INSERT INTO credit.journal_line(journal_id,line_no,ledger_account_id,debit,credit)
        VALUES(o.journal_id,1,c.principal_ledger_account_id,o.amount,0);
    INSERT INTO credit.journal_line(journal_id,line_no,ledger_account_id,debit,credit)
        VALUES(o.journal_id,2,p.deposit_ledger_account_id,0,o.amount);
    UPDATE credit.journal SET status='POSTED',posted_at=t WHERE journal_id=o.journal_id;
    UPDATE credit.loan_contract SET used_principal=o.principal_after,version=version+1,updated_at=t WHERE contract_id=c.contract_id;
    SELECT coalesce(sum(l.credit-l.debit),0) INTO deposit_balance FROM credit.journal_line l JOIN credit.journal j USING(journal_id)
        WHERE l.ledger_account_id=p.deposit_ledger_account_id AND j.status='POSTED';
    UPDATE credit.drawdown_operation SET status='SUCCEEDED',deposit_balance_after=deposit_balance
        WHERE operation_id=oid RETURNING * INTO o;
    PERFORM credit.validate_drawdown_result(oid);
    RETURN NEXT o;
END $$;

-- Never grant the app direct writes to observations, destination bindings or success results.
REVOKE ALL ON credit.drawdown_eligibility,credit.contract_payout,credit.drawdown_operation FROM PUBLIC,fink_credit_app;
GRANT SELECT ON credit.drawdown_eligibility,credit.contract_payout,credit.drawdown_operation TO fink_credit_app;
REVOKE ALL ON FUNCTION credit.reserve_drawdown(uuid,uuid,numeric,text),credit.execute_drawdown(uuid) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION credit.reserve_drawdown(uuid,uuid,numeric,text),credit.execute_drawdown(uuid) TO fink_credit_app;
REVOKE ALL ON FUNCTION credit.assert_drawdown_journal(uuid),credit.validate_drawdown_result(uuid) FROM PUBLIC;
