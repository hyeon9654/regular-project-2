DO $$ BEGIN
 IF current_database()<>'fink_credit_dev' OR current_user<>'fink_credit_migrator' OR inet_server_port()<>15432 OR host(inet_server_addr())<>'127.0.0.1'
 OR NOT EXISTS(SELECT 1 FROM credit_guard.environment_marker WHERE singleton AND project_code='credit-extension-dev-v1') THEN RAISE EXCEPTION 'CREDIT_DATABASE_IDENTITY_REJECTED'; END IF;
END $$;
CREATE TABLE credit.finance_enrollment(contract_id uuid PRIMARY KEY REFERENCES credit.loan_contract(contract_id),enrolled_at timestamptz NOT NULL DEFAULT clock_timestamp());
CREATE TABLE credit.interest_credit_consent(
 consent_id uuid PRIMARY KEY DEFAULT gen_random_uuid(),contract_id uuid NOT NULL REFERENCES credit.finance_enrollment(contract_id),
 member_id uuid NOT NULL REFERENCES credit.test_member(member_id),policy_version text NOT NULL CHECK(policy_version='INTEREST_CREDIT_V1'),
 enabled boolean NOT NULL,recorded_at timestamptz NOT NULL DEFAULT clock_timestamp()
);
CREATE TABLE credit.invoice_review(
 invoice_id uuid PRIMARY KEY REFERENCES credit.interest_invoice(invoice_id),staff_id uuid NOT NULL REFERENCES credit.demo_principal(principal_id),
 revised_due date NOT NULL,reason text NOT NULL CHECK(length(btrim(reason)) BETWEEN 1 AND 1000),recorded_at timestamptz NOT NULL DEFAULT clock_timestamp()
);
CREATE TABLE credit.finance_payment(
 payment_id uuid PRIMARY KEY DEFAULT gen_random_uuid(),member_id uuid NOT NULL REFERENCES credit.test_member(member_id),
 contract_id uuid NOT NULL REFERENCES credit.finance_enrollment(contract_id),kind text NOT NULL CHECK(kind IN('AUTO','GENERAL','PRINCIPAL')),
 request_key text NOT NULL CHECK(request_key ~ '^[A-Za-z0-9._:-]{1,128}$'),requested numeric NOT NULL CHECK(requested>=0 AND requested=trunc(requested)),
 status text NOT NULL CHECK(status IN('PROCESSING','SUCCEEDED','NO_FUNDS')),transaction_id xid8 NOT NULL DEFAULT pg_current_xact_id(),
 journal_id uuid UNIQUE REFERENCES credit.journal(journal_id) DEFERRABLE INITIALLY DEFERRED,
 borrow_operation uuid UNIQUE REFERENCES credit.drawdown_operation(operation_id),principal_operation uuid UNIQUE REFERENCES credit.drawdown_operation(operation_id),
 normal_paid numeric NOT NULL DEFAULT 0 CHECK(normal_paid>=0 AND normal_paid=trunc(normal_paid)),
 overdue_paid numeric NOT NULL DEFAULT 0 CHECK(overdue_paid>=0 AND overdue_paid=trunc(overdue_paid)),
 principal_paid numeric NOT NULL DEFAULT 0 CHECK(principal_paid>=0 AND principal_paid=trunc(principal_paid)),
 borrowed numeric NOT NULL DEFAULT 0 CHECK(borrowed>=0 AND borrowed=trunc(borrowed)),
 principal_after numeric,available_after numeric,cash_after numeric,executed_at timestamptz,
 UNIQUE(member_id,kind,request_key),CHECK((kind='AUTO' AND requested=0) OR(kind<>'AUTO' AND requested>0)),
 CHECK(status='PROCESSING' OR (principal_after>=0 AND available_after>=0 AND cash_after>=0 AND executed_at IS NOT NULL)),
 CHECK(status<>'SUCCEEDED' OR kind='AUTO' OR normal_paid+overdue_paid+principal_paid=requested)
);
CREATE TABLE credit.invoice_allocation(
 payment_id uuid NOT NULL REFERENCES credit.finance_payment(payment_id),invoice_id uuid NOT NULL REFERENCES credit.interest_invoice(invoice_id),
 normal_paid numeric NOT NULL CHECK(normal_paid>=0 AND normal_paid=trunc(normal_paid)),overdue_paid numeric NOT NULL CHECK(overdue_paid>=0 AND overdue_paid=trunc(overdue_paid)),
 PRIMARY KEY(payment_id,invoice_id),CHECK(normal_paid+overdue_paid>0)
);
CREATE INDEX ix_invoice_allocation_invoice ON credit.invoice_allocation(invoice_id);
INSERT INTO credit.ledger_account(ledger_account_id,code,account_class,normal_side) VALUES
 (gen_random_uuid(),'CREDIT_NORMAL_INTEREST','REVENUE','CREDIT'),(gen_random_uuid(),'CREDIT_OVERDUE_INTEREST','REVENUE','CREDIT');
CREATE VIEW credit.invoice_balance AS
 SELECT i.*,coalesce(r.revised_due,i.due_date) AS effective_due,
 (i.collection_state='READY' OR r.invoice_id IS NOT NULL) AS collection_authorized,
 i.normal_due-coalesce((SELECT sum(a.normal_paid) FROM credit.invoice_allocation a WHERE a.invoice_id=i.invoice_id),0) AS normal_unpaid,
 i.overdue_due-coalesce((SELECT sum(a.overdue_paid) FROM credit.invoice_allocation a WHERE a.invoice_id=i.invoice_id),0) AS overdue_unpaid
 FROM credit.interest_invoice i LEFT JOIN credit.invoice_review r USING(invoice_id);
CREATE FUNCTION credit.require_finance_ready(cid uuid) RETURNS void LANGUAGE plpgsql AS $$
DECLARE c credit.loan_contract%ROWTYPE; yesterday date:=((clock_timestamp() AT TIME ZONE 'Asia/Seoul')::date-1);
BEGIN
 SELECT * INTO c FROM credit.loan_contract WHERE contract_id=cid;
 IF EXISTS(SELECT 1 FROM generate_series(c.start_date::timestamp,yesterday::timestamp,interval '1 day') g
 WHERE NOT EXISTS(SELECT 1 FROM credit.daily_interest i WHERE i.contract_id=cid AND i.business_date=g::date)) THEN RAISE EXCEPTION 'CREDIT_BILLING_BLOCKED'; END IF;
 -- Missing due invoices must be recovered before releasing new money or allocating repayment.
 IF EXISTS(SELECT 1 FROM generate_series(c.start_date::timestamp,yesterday::timestamp,interval '1 day') g
 WHERE extract(day FROM g)=c.payment_day AND g::date>c.start_date AND NOT EXISTS(SELECT 1 FROM credit.interest_invoice i WHERE i.contract_id=cid AND i.due_date=g::date))
 THEN RAISE EXCEPTION 'CREDIT_BILLING_BLOCKED'; END IF;
END $$;
CREATE FUNCTION credit.enable_finance(actor uuid,cid uuid) RETURNS void LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
BEGIN
 PERFORM contract_id FROM credit.loan_contract WHERE contract_id=cid AND member_id=actor FOR UPDATE;
 IF NOT FOUND THEN RAISE EXCEPTION 'CREDIT_CONTRACT_OWNER_MISMATCH';END IF;
 INSERT INTO credit.finance_enrollment VALUES(cid,clock_timestamp()) ON CONFLICT DO NOTHING;
END $$;
CREATE FUNCTION credit.finance_funding_clear(cid uuid) RETURNS void LANGUAGE plpgsql AS $$
DECLARE c credit.loan_contract%ROWTYPE;e credit.drawdown_eligibility%ROWTYPE;t timestamptz;
BEGIN
 SELECT * INTO c FROM credit.loan_contract WHERE contract_id=cid;
 SELECT * INTO e FROM credit.drawdown_eligibility WHERE member_id=c.member_id FOR SHARE;t:=clock_timestamp();
 IF e.member_id IS NULL OR NOT e.confirmed OR e.frozen<>'CLEAR' OR e.observed_at>t OR t-e.observed_at>=interval '60 seconds'
 THEN RAISE EXCEPTION 'CREDIT_REPAYMENT_CLEARANCE_REQUIRED'; END IF;
END $$;
CREATE FUNCTION credit.finance_consent(actor uuid,cid uuid,yes boolean,ver text) RETURNS uuid LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
DECLARE id uuid;
BEGIN
 PERFORM contract_id FROM credit.loan_contract WHERE contract_id=cid AND member_id=actor AND status='ACTIVE' FOR UPDATE;
 IF NOT FOUND THEN RAISE EXCEPTION 'CREDIT_FORBIDDEN'; END IF;
 INSERT INTO credit.finance_enrollment VALUES(cid,clock_timestamp()) ON CONFLICT DO NOTHING;
 INSERT INTO credit.interest_credit_consent(contract_id,member_id,policy_version,enabled) VALUES(cid,actor,ver,yes) RETURNING consent_id INTO id;RETURN id;
END $$;
CREATE FUNCTION credit.review_late_invoice(actor uuid,iid uuid,d date,why text) RETURNS void LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
BEGIN
 IF NOT EXISTS(SELECT 1 FROM credit.demo_principal WHERE principal_id=actor AND role='STAFF' AND can_approve) THEN RAISE EXCEPTION 'CREDIT_FORBIDDEN'; END IF;
 IF d<=(clock_timestamp() AT TIME ZONE 'Asia/Seoul')::date OR NOT EXISTS(SELECT 1 FROM credit.interest_invoice WHERE invoice_id=iid AND collection_state='LATE_BILLING_REVIEW')
 THEN RAISE EXCEPTION 'CREDIT_INVALID_INPUT'; END IF;
 INSERT INTO credit.invoice_review VALUES(iid,actor,d,why,clock_timestamp());
END $$;
CREATE FUNCTION credit.guard_finance_payment() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 IF TG_OP='DELETE' OR current_user<>'fink_credit_migrator' THEN RAISE EXCEPTION 'CREDIT_PAYMENT_WRITE_FORBIDDEN'; END IF;
 IF TG_OP='UPDATE' AND (OLD.status<>'PROCESSING' OR ROW(NEW.payment_id,NEW.member_id,NEW.contract_id,NEW.kind,NEW.request_key,NEW.requested,NEW.transaction_id)
 IS DISTINCT FROM ROW(OLD.payment_id,OLD.member_id,OLD.contract_id,OLD.kind,OLD.request_key,OLD.requested,OLD.transaction_id)) THEN RAISE EXCEPTION 'CREDIT_PAYMENT_IMMUTABLE'; END IF;
 IF NEW.transaction_id<>pg_current_xact_id() THEN RAISE EXCEPTION 'CREDIT_PAYMENT_WRITE_FORBIDDEN'; END IF;RETURN NEW;
END $$;
CREATE TRIGGER tr_finance_payment BEFORE INSERT OR UPDATE OR DELETE ON credit.finance_payment FOR EACH ROW EXECUTE FUNCTION credit.guard_finance_payment();
CREATE FUNCTION credit.guard_interest_journal() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE jid uuid;oid uuid;
BEGIN
 IF TG_TABLE_NAME='journal' THEN
  IF TG_OP='DELETE' THEN jid:=OLD.journal_id;oid:=OLD.operation_id;ELSE jid:=NEW.journal_id;oid:=NEW.operation_id;END IF;
 ELSE
  IF TG_OP='DELETE' THEN jid:=OLD.journal_id;ELSE jid:=NEW.journal_id;END IF;
  SELECT operation_id INTO oid FROM credit.journal WHERE journal_id=jid;
 END IF;
 IF EXISTS(SELECT 1 FROM credit.finance_payment WHERE payment_id=oid) OR EXISTS(SELECT 1 FROM credit.journal WHERE journal_id=jid AND event_type='CREDIT_INTEREST_PAYMENT')
 OR(TG_TABLE_NAME='journal' AND TG_OP<>'DELETE' AND (to_jsonb(NEW)->>'event_type')='CREDIT_INTEREST_PAYMENT') THEN
  IF current_user<>'fink_credit_migrator' OR TG_OP='DELETE' OR NOT EXISTS(SELECT 1 FROM credit.finance_payment WHERE payment_id=oid AND journal_id=jid AND status='PROCESSING' AND transaction_id=pg_current_xact_id())
  THEN RAISE EXCEPTION 'CREDIT_PAYMENT_WRITE_FORBIDDEN'; END IF;
 END IF;
 IF TG_OP='DELETE' THEN RETURN OLD;END IF;RETURN NEW;
END $$;
CREATE TRIGGER zy_interest_journal BEFORE INSERT OR UPDATE OR DELETE ON credit.journal FOR EACH ROW EXECUTE FUNCTION credit.guard_interest_journal();
CREATE TRIGGER zy_interest_lines BEFORE INSERT OR UPDATE OR DELETE ON credit.journal_line FOR EACH ROW EXECUTE FUNCTION credit.guard_interest_journal();
CREATE FUNCTION credit.check_finance_payment() RETURNS trigger LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
DECLARE oid uuid;p credit.finance_payment%ROWTYPE;dep uuid;n uuid;o uuid;j credit.journal%ROWTYPE;
BEGIN
 IF TG_TABLE_NAME='finance_payment' THEN oid:=NEW.payment_id;
 ELSIF TG_TABLE_NAME='invoice_allocation' THEN oid:=NEW.payment_id;
 ELSE SELECT operation_id INTO oid FROM credit.journal WHERE journal_id=NEW.journal_id; END IF;
 SELECT * INTO p FROM credit.finance_payment WHERE payment_id=oid;IF NOT FOUND THEN RETURN NULL;END IF;
 IF p.status NOT IN('SUCCEEDED','NO_FUNDS') THEN RAISE EXCEPTION 'CREDIT_PAYMENT_INCOMPLETE'; END IF;
 IF (SELECT coalesce(sum(normal_paid),0) FROM credit.invoice_allocation WHERE payment_id=oid)<>p.normal_paid OR
 (SELECT coalesce(sum(overdue_paid),0) FROM credit.invoice_allocation WHERE payment_id=oid)<>p.overdue_paid OR
 EXISTS(SELECT 1 FROM credit.invoice_balance WHERE normal_unpaid<0 OR overdue_unpaid<0) THEN RAISE EXCEPTION 'CREDIT_PAYMENT_INTEGRITY'; END IF;
 IF (p.normal_paid+p.overdue_paid>0) IS DISTINCT FROM (p.journal_id IS NOT NULL) THEN RAISE EXCEPTION 'CREDIT_PAYMENT_INTEGRITY'; END IF;
 IF p.journal_id IS NOT NULL THEN
  SELECT * INTO j FROM credit.journal WHERE journal_id=p.journal_id;
  SELECT deposit_ledger_account_id INTO dep FROM credit.contract_payout WHERE contract_id=p.contract_id;
  SELECT ledger_account_id INTO n FROM credit.ledger_account WHERE code='CREDIT_NORMAL_INTEREST' AND account_class='REVENUE' AND normal_side='CREDIT';
  SELECT ledger_account_id INTO o FROM credit.ledger_account WHERE code='CREDIT_OVERDUE_INTEREST' AND account_class='REVENUE' AND normal_side='CREDIT';
  IF j.status<>'POSTED' OR j.event_type<>'CREDIT_INTEREST_PAYMENT' OR j.operation_id<>oid OR
   (SELECT coalesce(sum(debit),0) FROM credit.journal_line WHERE journal_id=j.journal_id AND ledger_account_id=dep)<>p.normal_paid+p.overdue_paid OR
   (SELECT coalesce(sum(credit),0) FROM credit.journal_line WHERE journal_id=j.journal_id AND ledger_account_id=n)<>p.normal_paid OR
   (SELECT coalesce(sum(credit),0) FROM credit.journal_line WHERE journal_id=j.journal_id AND ledger_account_id=o)<>p.overdue_paid OR
   EXISTS(SELECT 1 FROM credit.journal_line WHERE journal_id=j.journal_id AND ledger_account_id NOT IN(dep,n,o)) THEN RAISE EXCEPTION 'CREDIT_PAYMENT_INTEGRITY'; END IF;
 END IF;
 IF p.principal_paid>0 AND NOT EXISTS(SELECT 1 FROM credit.drawdown_operation WHERE operation_id=p.principal_operation AND status='SUCCEEDED' AND operation_kind='REPAYMENT' AND amount=p.principal_paid AND contract_id=p.contract_id) THEN RAISE EXCEPTION 'CREDIT_PAYMENT_INTEGRITY'; END IF;
 IF p.borrowed>0 AND NOT EXISTS(SELECT 1 FROM credit.drawdown_operation WHERE operation_id=p.borrow_operation AND status='SUCCEEDED' AND operation_kind='DRAWDOWN' AND amount=p.borrowed AND contract_id=p.contract_id) THEN RAISE EXCEPTION 'CREDIT_PAYMENT_INTEGRITY'; END IF;
 RETURN NULL;
END $$;
CREATE CONSTRAINT TRIGGER ct_payment AFTER INSERT OR UPDATE ON credit.finance_payment DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION credit.check_finance_payment();
CREATE CONSTRAINT TRIGGER ct_payment_journal AFTER INSERT OR UPDATE ON credit.journal DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION credit.check_finance_payment();
CREATE CONSTRAINT TRIGGER ct_payment_lines AFTER INSERT OR UPDATE ON credit.journal_line DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION credit.check_finance_payment();
CREATE CONSTRAINT TRIGGER ct_payment_allocation AFTER INSERT ON credit.invoice_allocation DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION credit.check_finance_payment();
CREATE TRIGGER tr_allocation_immutable BEFORE UPDATE OR DELETE ON credit.invoice_allocation FOR EACH ROW EXECUTE FUNCTION credit.immutable_workflow_history();
CREATE TRIGGER tr_interest_consent_immutable BEFORE UPDATE OR DELETE ON credit.interest_credit_consent FOR EACH ROW EXECUTE FUNCTION credit.immutable_workflow_history();
CREATE TRIGGER tr_invoice_review_immutable BEFORE UPDATE OR DELETE ON credit.invoice_review FOR EACH ROW EXECUTE FUNCTION credit.immutable_workflow_history();
CREATE FUNCTION credit.pay_finance(actor uuid,cid uuid,mode text,requested_amount numeric,k text)
RETURNS SETOF credit.finance_payment LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
DECLARE result credit.finance_payment%ROWTYPE;c credit.loan_contract%ROWTYPE;p credit.contract_payout%ROWTYPE;a credit.customer_account%ROWTYPE;
 total_n numeric;total_o numeric;cash numeric;budget numeric;borrow_n numeric:=0;left_n numeric;left_o numeric;take_n numeric;take_o numeric;
 op credit.drawdown_operation%ROWTYPE;inv record;income_n uuid;income_o uuid;principal_n numeric:=0;t timestamptz;
BEGIN
 IF current_setting('transaction_isolation')<>'read committed' THEN RAISE EXCEPTION 'CREDIT_TRANSACTION_REQUIRED';END IF;
 INSERT INTO credit.finance_payment(member_id,contract_id,kind,request_key,requested,status) VALUES(actor,cid,mode,k,requested_amount,'PROCESSING')
 ON CONFLICT(member_id,kind,request_key) DO NOTHING;
 SELECT * INTO result FROM credit.finance_payment WHERE member_id=actor AND kind=mode AND request_key=k FOR UPDATE;
 IF result.contract_id<>cid OR result.requested<>requested_amount THEN RAISE EXCEPTION 'CREDIT_IDEMPOTENCY_CONFLICT';END IF;
 SELECT * INTO c FROM credit.loan_contract WHERE contract_id=cid FOR UPDATE;
 IF c.member_id IS DISTINCT FROM actor THEN RAISE EXCEPTION 'CREDIT_CONTRACT_OWNER_MISMATCH';END IF;
 IF result.status IN('SUCCEEDED','NO_FUNDS') THEN RETURN NEXT result;RETURN;END IF;
 IF c.status<>'ACTIVE' THEN RAISE EXCEPTION 'CREDIT_CONTRACT_NOT_ACTIVE';END IF;
 PERFORM credit.require_finance_ready(cid);PERFORM credit.finance_funding_clear(cid);
 SELECT * INTO p FROM credit.contract_payout WHERE contract_id=cid FOR SHARE;
 SELECT * INTO a FROM credit.customer_account WHERE account_id=p.customer_account_id FOR UPDATE;
 IF a.member_id IS DISTINCT FROM actor OR a.status<>'ACTIVE' OR a.account_kind<>'CASH' OR a.currency<>'KRW' THEN RAISE EXCEPTION 'CREDIT_INVALID_PAYOUT_ACCOUNT';END IF;
 PERFORM ledger_account_id FROM credit.ledger_account WHERE ledger_account_id IN(c.principal_ledger_account_id,p.deposit_ledger_account_id) ORDER BY ledger_account_id FOR UPDATE;
 PERFORM invoice_id FROM credit.interest_invoice WHERE contract_id=cid ORDER BY invoice_id FOR UPDATE;
 SELECT coalesce(sum(normal_unpaid),0),coalesce(sum(overdue_unpaid),0) INTO total_n,total_o FROM credit.invoice_balance WHERE contract_id=cid
 AND(mode<>'AUTO' OR(collection_authorized AND effective_due<=(clock_timestamp() AT TIME ZONE 'Asia/Seoul')::date));
 IF mode='PRINCIPAL' AND total_n+total_o>0 THEN RAISE EXCEPTION 'CREDIT_PRIORITY_DEBT_PRESENT';END IF;
 IF mode<>'AUTO' AND requested_amount>c.used_principal+total_n+total_o THEN RAISE EXCEPTION 'CREDIT_EXCEEDS_TOTAL_DEBT';END IF;
 SELECT coalesce(sum(l.credit-l.debit),0) INTO cash FROM credit.journal_line l JOIN credit.journal j USING(journal_id) WHERE l.ledger_account_id=p.deposit_ledger_account_id AND j.status='POSTED';
 IF cash<0 THEN RAISE EXCEPTION 'CREDIT_LEDGER_INTEGRITY_FAILURE';END IF;
 IF mode='AUTO' AND cash<total_n+total_o AND coalesce((SELECT enabled FROM credit.interest_credit_consent WHERE contract_id=cid ORDER BY recorded_at DESC,consent_id DESC LIMIT 1),false) THEN
  -- Restricted/unknown/exhausted eligibility skips only borrowing; available cash remains usable.
  BEGIN
   borrow_n:=least(total_n+total_o-cash,c.agreed_limit-c.used_principal);
   IF borrow_n>0 THEN
    SELECT * INTO op FROM credit.reserve_drawdown(actor,cid,borrow_n,'sys.pay.'||result.payment_id::text||':borrow');
    SELECT * INTO op FROM credit.execute_drawdown(op.operation_id);cash:=cash+borrow_n;
    UPDATE credit.finance_payment SET borrow_operation=op.operation_id,borrowed=borrow_n WHERE payment_id=result.payment_id;
   END IF;
  EXCEPTION WHEN raise_exception THEN
   IF SQLERRM IN('CREDIT_ELIGIBILITY_RESTRICTED','CREDIT_ELIGIBILITY_UNKNOWN','CREDIT_ELIGIBILITY_EXPIRED','CREDIT_OUTSIDE_CONTRACT_TERM','CREDIT_DELINQUENT','CREDIT_CLOSING') THEN borrow_n:=0;
   ELSE RAISE;END IF;
  END;
 END IF;
 IF mode='AUTO' THEN budget:=least(cash,total_n+total_o);ELSE budget:=requested_amount;IF budget>cash THEN RAISE EXCEPTION 'CREDIT_INSUFFICIENT_CASH';END IF;END IF;
 left_o:=least(budget,total_o);left_n:=least(budget-left_o,total_n);principal_n:=CASE WHEN mode='AUTO' THEN 0 ELSE budget-left_o-left_n END;
 UPDATE credit.finance_payment SET overdue_paid=left_o,normal_paid=left_n,principal_paid=principal_n WHERE payment_id=result.payment_id;
 FOR inv IN SELECT * FROM credit.invoice_balance WHERE contract_id=cid AND(mode<>'AUTO' OR(collection_authorized AND effective_due<=(clock_timestamp() AT TIME ZONE 'Asia/Seoul')::date)) ORDER BY effective_due,invoice_id LOOP
  take_o:=least(left_o,inv.overdue_unpaid);take_n:=least(left_n,inv.normal_unpaid);
  IF take_o+take_n>0 THEN INSERT INTO credit.invoice_allocation VALUES(result.payment_id,inv.invoice_id,take_n,take_o);END IF;
  left_o:=left_o-take_o;left_n:=left_n-take_n;
 END LOOP;
 SELECT * INTO result FROM credit.finance_payment WHERE payment_id=result.payment_id;
 IF result.normal_paid+result.overdue_paid>0 THEN
  SELECT ledger_account_id INTO income_n FROM credit.ledger_account WHERE code='CREDIT_NORMAL_INTEREST' AND account_class='REVENUE' AND normal_side='CREDIT';
  SELECT ledger_account_id INTO income_o FROM credit.ledger_account WHERE code='CREDIT_OVERDUE_INTEREST' AND account_class='REVENUE' AND normal_side='CREDIT';
  t:=clock_timestamp();UPDATE credit.finance_payment SET journal_id=gen_random_uuid() WHERE payment_id=result.payment_id RETURNING * INTO result;
  INSERT INTO credit.journal(journal_id,operation_id,operation_leg,event_type,business_date,occurred_at) VALUES(result.journal_id,result.payment_id,'INTEREST_PAYMENT','CREDIT_INTEREST_PAYMENT',(t AT TIME ZONE 'Asia/Seoul')::date,t);
  INSERT INTO credit.journal_line VALUES(result.journal_id,1,p.deposit_ledger_account_id,result.normal_paid+result.overdue_paid,0);
  IF result.normal_paid>0 THEN INSERT INTO credit.journal_line VALUES(result.journal_id,2,income_n,0,result.normal_paid);END IF;
  IF result.overdue_paid>0 THEN INSERT INTO credit.journal_line VALUES(result.journal_id,3,income_o,0,result.overdue_paid);END IF;
  UPDATE credit.journal SET status='POSTED',posted_at=t WHERE journal_id=result.journal_id;
 END IF;
 IF principal_n>0 THEN
  SELECT * INTO op FROM credit.reserve_repayment(actor,cid,principal_n,'sys.pay.'||result.payment_id::text||':principal');
  SELECT * INTO op FROM credit.execute_repayment(op.operation_id);
  UPDATE credit.finance_payment SET principal_operation=op.operation_id WHERE payment_id=result.payment_id;
 END IF;
 SELECT * INTO c FROM credit.loan_contract WHERE contract_id=cid;
 SELECT coalesce(sum(l.credit-l.debit),0) INTO cash FROM credit.journal_line l JOIN credit.journal j USING(journal_id) WHERE l.ledger_account_id=p.deposit_ledger_account_id AND j.status='POSTED';
 UPDATE credit.finance_payment SET status=CASE WHEN budget=0 THEN 'NO_FUNDS' ELSE 'SUCCEEDED' END,principal_after=c.used_principal,available_after=c.agreed_limit-c.used_principal,cash_after=cash,executed_at=clock_timestamp() WHERE payment_id=result.payment_id RETURNING * INTO result;
 RETURN NEXT result;
END $$;
REVOKE ALL ON credit.finance_enrollment,credit.interest_credit_consent,credit.invoice_review,credit.finance_payment,credit.invoice_allocation FROM PUBLIC,fink_credit_app;
GRANT SELECT ON credit.finance_enrollment,credit.interest_credit_consent,credit.invoice_review,credit.finance_payment,credit.invoice_allocation,credit.invoice_balance TO fink_credit_app;
REVOKE ALL ON FUNCTION credit.require_finance_ready(uuid),credit.finance_funding_clear(uuid),credit.guard_finance_payment(),credit.guard_interest_journal(),credit.check_finance_payment(),credit.finance_consent(uuid,uuid,boolean,text),credit.review_late_invoice(uuid,uuid,date,text),credit.pay_finance(uuid,uuid,text,numeric,text) FROM PUBLIC;
REVOKE ALL ON FUNCTION credit.enable_finance(uuid,uuid) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION credit.enable_finance(uuid,uuid) TO fink_credit_app;
GRANT EXECUTE ON FUNCTION credit.finance_consent(uuid,uuid,boolean,text),credit.review_late_invoice(uuid,uuid,date,text),credit.pay_finance(uuid,uuid,text,numeric,text) TO fink_credit_app;

-- Existing financial engines extended in place, not a second principal engine.
CREATE OR REPLACE FUNCTION credit.execute_drawdown(oid uuid) RETURNS SETOF credit.drawdown_operation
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
    IF EXISTS(SELECT 1 FROM credit.finance_enrollment WHERE contract_id=c.contract_id) THEN
      PERFORM credit.require_finance_ready(c.contract_id);
      IF EXISTS(SELECT 1 FROM credit.invoice_balance WHERE contract_id=c.contract_id AND collection_authorized AND effective_due<(clock_timestamp() AT TIME ZONE 'Asia/Seoul')::date AND normal_unpaid+overdue_unpaid>0) THEN RAISE EXCEPTION 'CREDIT_DELINQUENT'; END IF;
    END IF;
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
    IF EXISTS(SELECT 1 FROM credit.finance_enrollment WHERE contract_id=c.contract_id) THEN
      PERFORM credit.require_finance_ready(c.contract_id);PERFORM credit.finance_funding_clear(c.contract_id);
      IF EXISTS(SELECT 1 FROM credit.invoice_balance WHERE contract_id=c.contract_id AND normal_unpaid+overdue_unpaid>0) THEN RAISE EXCEPTION 'CREDIT_PRIORITY_DEBT_PRESENT'; END IF;
    ELSE
    IF e.contract_id IS NULL OR e.priority_debt_state='UNKNOWN' OR e.funding_state='UNKNOWN' THEN RAISE EXCEPTION 'CREDIT_REPAYMENT_CLEARANCE_REQUIRED'; END IF;
    IF e.priority_debt_state='DUE' THEN RAISE EXCEPTION 'CREDIT_PRIORITY_DEBT_PRESENT'; END IF;
    IF e.funding_state<>'CLEAR' THEN RAISE EXCEPTION 'CREDIT_ELIGIBILITY_RESTRICTED'; END IF;
    END IF;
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
