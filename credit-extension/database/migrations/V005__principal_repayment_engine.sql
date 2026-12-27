-- Extend the existing transaction table; no duplicate idempotency or balance table.
DO $$ BEGIN
 IF current_database()<>'fink_credit_dev' OR current_user<>'fink_credit_migrator'
 OR host(inet_server_addr())<>'127.0.0.1' OR inet_server_port()<>15432
 OR NOT EXISTS(SELECT 1 FROM credit_guard.environment_marker WHERE singleton AND project_code='credit-extension-dev-v1')
 THEN RAISE EXCEPTION 'CREDIT_DATABASE_IDENTITY_REJECTED'; END IF;
END $$;
ALTER TABLE credit.drawdown_operation DROP CONSTRAINT drawdown_operation_operation_kind_check;
ALTER TABLE credit.drawdown_operation ADD CHECK(operation_kind IN ('DRAWDOWN','REPAYMENT'));
ALTER TABLE credit.drawdown_operation DROP CONSTRAINT drawdown_operation_check;
ALTER TABLE credit.drawdown_operation ADD CHECK(status<>'SUCCEEDED' OR (journal_id IS NOT NULL AND payout_account_id IS NOT NULL
        AND principal_ledger_account_id IS NOT NULL AND deposit_ledger_account_id IS NOT NULL
        AND principal_before IS NOT NULL AND principal_after IS NOT NULL AND available_after IS NOT NULL
        AND deposit_balance_after IS NOT NULL AND contract_version_before IS NOT NULL
        AND contract_version_after IS NOT NULL AND executed_at IS NOT NULL
        AND principal_before>=0 AND principal_after=(CASE WHEN operation_kind='REPAYMENT' THEN principal_before-amount ELSE principal_before+amount END) AND principal_after>=0 AND available_after>=0
        AND contract_version_after=contract_version_before+1));
CREATE TABLE credit.repayment_clearance(
 contract_id uuid PRIMARY KEY REFERENCES credit.loan_contract(contract_id),
 priority_debt_state text NOT NULL CHECK(priority_debt_state IN ('UNKNOWN','NONE','DUE')),
 funding_state text NOT NULL CHECK(funding_state IN ('UNKNOWN','CLEAR','RESTRICTED')),
 source_kind text NOT NULL CHECK(source_kind='TEST_FIXTURE')
);
REVOKE ALL ON credit.repayment_clearance FROM PUBLIC,fink_credit_app;
GRANT SELECT ON credit.repayment_clearance TO fink_credit_app;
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
                  AND o.principal_after=(CASE WHEN o.operation_kind='REPAYMENT' THEN o.principal_before-o.amount ELSE o.principal_before+o.amount END)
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
CREATE OR REPLACE FUNCTION credit.assert_drawdown_journal(jid uuid) RETURNS void LANGUAGE plpgsql AS $$
BEGIN
    IF current_user<>'fink_credit_migrator' OR NOT EXISTS(
        SELECT 1 FROM credit.drawdown_operation o JOIN credit.journal j ON j.journal_id=o.journal_id
        WHERE o.journal_id=jid AND o.transaction_id=pg_current_xact_id() AND o.status='EXECUTING'
          AND j.operation_id=o.operation_id AND j.operation_leg=o.operation_kind AND j.event_type='CREDIT_'||o.operation_kind) THEN
        RAISE EXCEPTION 'CREDIT_PRINCIPAL_ENGINE_NOT_IMPLEMENTED';
    END IF;
END $$;
CREATE OR REPLACE FUNCTION credit.guard_drawdown_journal() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE row_j credit.journal%ROWTYPE;
BEGIN
    IF TG_OP='DELETE' THEN row_j:=OLD; ELSE row_j:=NEW; END IF;
    IF row_j.event_type IN ('CREDIT_DRAWDOWN','CREDIT_REPAYMENT') OR EXISTS(SELECT 1 FROM credit.drawdown_operation WHERE operation_id=row_j.operation_id) THEN
        IF current_user<>'fink_credit_migrator' OR TG_OP='DELETE' OR NOT EXISTS(
            SELECT 1 FROM credit.drawdown_operation o WHERE o.operation_id=row_j.operation_id
              AND o.journal_id=row_j.journal_id AND o.status='EXECUTING' AND o.transaction_id=pg_current_xact_id()
              AND row_j.operation_leg=o.operation_kind AND row_j.event_type='CREDIT_'||o.operation_kind AND row_j.currency='KRW') THEN
            RAISE EXCEPTION 'CREDIT_DRAWDOWN_WRITE_FORBIDDEN';
        END IF;
    END IF;
    RETURN row_j;
END $$;
CREATE OR REPLACE FUNCTION credit.validate_drawdown_result(oid uuid) RETURNS void LANGUAGE plpgsql AS $$
DECLARE o credit.drawdown_operation%ROWTYPE; c credit.loan_contract%ROWTYPE; j credit.journal%ROWTYPE; balance numeric;
BEGIN
    SELECT * INTO o FROM credit.drawdown_operation WHERE operation_id=oid;
    IF NOT FOUND OR o.status<>'SUCCEEDED' THEN RAISE EXCEPTION 'CREDIT_LEDGER_INTEGRITY_FAILURE'; END IF;
    SELECT * INTO c FROM credit.loan_contract WHERE contract_id=o.contract_id;
    SELECT * INTO j FROM credit.journal WHERE journal_id=o.journal_id;
    IF j.status IS DISTINCT FROM 'POSTED' OR j.operation_id<>o.operation_id OR j.operation_leg<>o.operation_kind
       OR j.event_type<>'CREDIT_'||o.operation_kind OR c.member_id<>o.member_id
       OR c.principal_ledger_account_id<>o.principal_ledger_account_id
       OR o.principal_after<>(CASE WHEN o.operation_kind='REPAYMENT' THEN o.principal_before-o.amount ELSE o.principal_before+o.amount END) OR o.available_after<>c.agreed_limit-o.principal_after
       OR NOT EXISTS(SELECT 1 FROM credit.contract_payout p WHERE p.contract_id=c.contract_id
            AND p.customer_account_id=o.payout_account_id AND p.deposit_ledger_account_id=o.deposit_ledger_account_id)
       OR (SELECT count(*) FROM credit.journal_line WHERE journal_id=o.journal_id)<>2
       OR NOT EXISTS(SELECT 1 FROM credit.journal_line WHERE journal_id=o.journal_id AND line_no=1
            AND ledger_account_id=o.principal_ledger_account_id AND debit=(CASE WHEN o.operation_kind='REPAYMENT' THEN 0 ELSE o.amount END) AND credit=(CASE WHEN o.operation_kind='REPAYMENT' THEN o.amount ELSE 0 END))
       OR NOT EXISTS(SELECT 1 FROM credit.journal_line WHERE journal_id=o.journal_id AND line_no=2
            AND ledger_account_id=o.deposit_ledger_account_id AND credit=(CASE WHEN o.operation_kind='REPAYMENT' THEN 0 ELSE o.amount END) AND debit=(CASE WHEN o.operation_kind='REPAYMENT' THEN o.amount ELSE 0 END)) THEN
        RAISE EXCEPTION 'CREDIT_LEDGER_INTEGRITY_FAILURE';
    END IF;
    SELECT coalesce(sum(l.debit-l.credit),0) INTO balance FROM credit.journal_line l JOIN credit.journal z USING(journal_id)
        WHERE l.ledger_account_id=c.principal_ledger_account_id AND z.status='POSTED';
    IF balance<>c.used_principal THEN RAISE EXCEPTION 'CREDIT_PRINCIPAL_LEDGER_MISMATCH'; END IF;
END $$;
CREATE OR REPLACE FUNCTION credit.check_drawdown_result() RETURNS trigger LANGUAGE plpgsql SECURITY DEFINER
SET search_path=pg_catalog,credit,pg_temp AS $$
DECLARE oid uuid;
BEGIN
    IF TG_TABLE_NAME='drawdown_operation' THEN oid:=NEW.operation_id;
    ELSIF TG_TABLE_NAME='journal' THEN
        SELECT operation_id INTO oid FROM credit.drawdown_operation WHERE journal_id=NEW.journal_id;
        IF oid IS NULL AND NEW.event_type IN ('CREDIT_DRAWDOWN','CREDIT_REPAYMENT') THEN RAISE EXCEPTION 'CREDIT_LEDGER_INTEGRITY_FAILURE'; END IF;
    ELSE
        SELECT operation_id INTO oid FROM credit.drawdown_operation
            WHERE journal_id=(CASE WHEN TG_OP='DELETE' THEN OLD.journal_id ELSE NEW.journal_id END);
    END IF;
    IF oid IS NOT NULL THEN PERFORM credit.validate_drawdown_result(oid); END IF;
    RETURN NULL;
END $$;
CREATE OR REPLACE FUNCTION credit.reserve_repayment(actor uuid, target uuid, requested numeric, request_key text)
RETURNS SETOF credit.drawdown_operation LANGUAGE plpgsql SECURITY DEFINER
SET search_path=pg_catalog,credit,pg_temp AS $$
DECLARE o credit.drawdown_operation%ROWTYPE;
BEGIN
    IF current_setting('transaction_isolation')<>'read committed' THEN RAISE EXCEPTION 'CREDIT_TRANSACTION_REQUIRED'; END IF;
    IF actor IS NULL OR NOT EXISTS(SELECT 1 FROM credit.test_member WHERE member_id=actor) THEN
        RAISE EXCEPTION 'CREDIT_UNVERIFIED_EXECUTION_CONTEXT';
    END IF;
    IF requested IS NULL OR requested<=0 OR requested<>trunc(requested) OR requested IN ('NaN'::numeric,'Infinity'::numeric) THEN
        RAISE EXCEPTION 'CREDIT_INVALID_REPAYMENT_AMOUNT';
    END IF;
    IF request_key IS NULL OR request_key !~ '^[A-Za-z0-9._:-]{1,128}$' THEN RAISE EXCEPTION 'CREDIT_INVALID_IDEMPOTENCY_KEY'; END IF;
    INSERT INTO credit.drawdown_operation(member_id,contract_id,idempotency_key,amount,status,operation_kind)
        VALUES(actor,target,request_key,trunc(requested),'PENDING','REPAYMENT') ON CONFLICT(member_id,operation_kind,idempotency_key) DO NOTHING;
    SELECT * INTO o FROM credit.drawdown_operation WHERE member_id=actor AND operation_kind='REPAYMENT'
        AND idempotency_key=request_key FOR UPDATE;
    IF o.contract_id IS DISTINCT FROM target OR o.amount<>requested THEN RAISE EXCEPTION 'CREDIT_IDEMPOTENCY_CONFLICT'; END IF;
    RETURN NEXT o;
END $$;
CREATE OR REPLACE FUNCTION credit.execute_repayment(oid uuid) RETURNS SETOF credit.drawdown_operation
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
DECLARE o credit.drawdown_operation%ROWTYPE; c credit.loan_contract%ROWTYPE;
        p credit.contract_payout%ROWTYPE; a credit.customer_account%ROWTYPE;
        e credit.repayment_clearance%ROWTYPE; t timestamptz; day date; balance numeric; deposit_balance numeric;
BEGIN
    IF current_setting('transaction_isolation')<>'read committed' THEN RAISE EXCEPTION 'CREDIT_TRANSACTION_REQUIRED'; END IF;
    SELECT * INTO o FROM credit.drawdown_operation WHERE operation_id=oid FOR UPDATE;
    IF NOT FOUND OR o.status<>'PENDING' OR o.operation_kind<>'REPAYMENT' OR o.transaction_id<>pg_current_xact_id() THEN
        RAISE EXCEPTION 'CREDIT_LEDGER_INTEGRITY_FAILURE';
    END IF;
    SELECT * INTO c FROM credit.loan_contract WHERE contract_id=o.contract_id FOR UPDATE;
    IF NOT FOUND THEN RAISE EXCEPTION 'CREDIT_CONTRACT_NOT_FOUND'; END IF;
    IF c.member_id<>o.member_id THEN RAISE EXCEPTION 'CREDIT_CONTRACT_OWNER_MISMATCH'; END IF;
    IF c.status<>'ACTIVE' THEN RAISE EXCEPTION 'CREDIT_CONTRACT_NOT_ACTIVE'; END IF;
    SELECT * INTO e FROM credit.repayment_clearance WHERE contract_id=c.contract_id FOR SHARE;
    SELECT * INTO p FROM credit.contract_payout WHERE contract_id=c.contract_id FOR SHARE;
    IF NOT FOUND THEN RAISE EXCEPTION 'CREDIT_INVALID_PAYOUT_ACCOUNT'; END IF;
    SELECT * INTO a FROM credit.customer_account WHERE account_id=p.customer_account_id FOR UPDATE;
    PERFORM ledger_account_id FROM credit.ledger_account WHERE ledger_account_id IN
        (c.principal_ledger_account_id,p.deposit_ledger_account_id) ORDER BY ledger_account_id FOR UPDATE;
    -- All waits above must finish before evaluating the current time and observation age.
    t:=clock_timestamp(); day:=(t AT TIME ZONE 'Asia/Seoul')::date;
    IF e.contract_id IS NULL OR e.priority_debt_state='UNKNOWN' OR e.funding_state='UNKNOWN' THEN RAISE EXCEPTION 'CREDIT_REPAYMENT_CLEARANCE_REQUIRED'; END IF;
    IF e.priority_debt_state='DUE' THEN RAISE EXCEPTION 'CREDIT_PRIORITY_DEBT_PRESENT'; END IF;
    IF e.funding_state<>'CLEAR' THEN RAISE EXCEPTION 'CREDIT_ELIGIBILITY_RESTRICTED'; END IF;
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
    IF o.amount>c.used_principal THEN RAISE EXCEPTION 'CREDIT_EXCEEDS_PRINCIPAL'; END IF;
    SELECT coalesce(sum(l.credit-l.debit),0) INTO deposit_balance FROM credit.journal_line l JOIN credit.journal j USING(journal_id)
      WHERE l.ledger_account_id=p.deposit_ledger_account_id AND j.status='POSTED';
    IF o.amount>deposit_balance THEN RAISE EXCEPTION 'CREDIT_INSUFFICIENT_CASH'; END IF;
    UPDATE credit.drawdown_operation SET status='EXECUTING',journal_id=gen_random_uuid(),payout_account_id=a.account_id,
        principal_ledger_account_id=c.principal_ledger_account_id,deposit_ledger_account_id=p.deposit_ledger_account_id,
        principal_before=c.used_principal,principal_after=c.used_principal-amount,
        available_after=c.agreed_limit-c.used_principal+amount,
        contract_version_before=c.version,contract_version_after=c.version+1,executed_at=t
        WHERE operation_id=oid RETURNING * INTO o;
    INSERT INTO credit.journal(journal_id,operation_id,operation_leg,event_type,business_date,occurred_at)
        VALUES(o.journal_id,o.operation_id,'REPAYMENT','CREDIT_REPAYMENT',day,t);
    INSERT INTO credit.journal_line(journal_id,line_no,ledger_account_id,debit,credit)
        VALUES(o.journal_id,1,c.principal_ledger_account_id,0,o.amount);
    INSERT INTO credit.journal_line(journal_id,line_no,ledger_account_id,debit,credit)
        VALUES(o.journal_id,2,p.deposit_ledger_account_id,o.amount,0);
    UPDATE credit.journal SET status='POSTED',posted_at=t WHERE journal_id=o.journal_id;
    UPDATE credit.loan_contract SET used_principal=o.principal_after,version=version+1,updated_at=t WHERE contract_id=c.contract_id;
    SELECT coalesce(sum(l.credit-l.debit),0) INTO deposit_balance FROM credit.journal_line l JOIN credit.journal j USING(journal_id)
        WHERE l.ledger_account_id=p.deposit_ledger_account_id AND j.status='POSTED';
    UPDATE credit.drawdown_operation SET status='SUCCEEDED',deposit_balance_after=deposit_balance
        WHERE operation_id=oid RETURNING * INTO o;
    PERFORM credit.validate_drawdown_result(oid);
    RETURN NEXT o;
END $$;
REVOKE ALL ON FUNCTION credit.reserve_repayment(uuid,uuid,numeric,text),credit.execute_repayment(uuid) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION credit.reserve_repayment(uuid,uuid,numeric,text),credit.execute_repayment(uuid) TO fink_credit_app;
