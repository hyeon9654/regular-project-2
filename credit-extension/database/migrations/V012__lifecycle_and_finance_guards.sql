DO $$ BEGIN
 IF current_database()<>'fink_credit_dev' OR current_user<>'fink_credit_migrator' OR inet_server_port()<>15432 OR host(inet_server_addr())<>'127.0.0.1'
 OR NOT EXISTS(SELECT 1 FROM credit_guard.environment_marker WHERE singleton AND project_code='credit-extension-dev-v1') THEN RAISE EXCEPTION 'CREDIT_DATABASE_IDENTITY_REJECTED';END IF;
END $$;
ALTER TABLE credit.interest_invoice ADD COLUMN rounding_policy text NOT NULL DEFAULT 'LEGACY_SEPARATE' CHECK(rounding_policy IN('LEGACY_SEPARATE','TOTAL_ONCE'));
DO $$ DECLARE r record;BEGIN
 FOR r IN SELECT conname FROM pg_constraint WHERE conrelid='credit.interest_invoice'::regclass AND contype='c' AND ((pg_get_constraintdef(oid) LIKE '%normal_accrued%' AND pg_get_constraintdef(oid) LIKE '%normal_carry_in%') OR(pg_get_constraintdef(oid) LIKE '%overdue_accrued%' AND pg_get_constraintdef(oid) LIKE '%overdue_carry_in%')) LOOP
 EXECUTE format('ALTER TABLE credit.interest_invoice DROP CONSTRAINT %I',r.conname);END LOOP;
END $$;
ALTER TABLE credit.interest_invoice ADD CHECK(normal_accrued+normal_carry_in+overdue_accrued+overdue_carry_in=normal_due+overdue_due+normal_carry_out+overdue_carry_out);
ALTER TABLE credit.interest_invoice ADD CHECK(rounding_policy='LEGACY_SEPARATE' OR normal_carry_out+overdue_carry_out<1);
CREATE TABLE credit.contract_extension(
 extension_id uuid PRIMARY KEY DEFAULT gen_random_uuid(),contract_id uuid NOT NULL REFERENCES credit.loan_contract(contract_id),member_id uuid NOT NULL REFERENCES credit.test_member(member_id),
 status text NOT NULL CHECK(status IN('REQUESTED','APPROVED','REJECTED','AGREED','APPLIED')),
 old_maturity date NOT NULL,new_maturity date NOT NULL,annual_rate numeric CHECK(annual_rate BETWEEN 0 AND .12 AND annual_rate=trunc(annual_rate,12)),
 conditions_version uuid NOT NULL DEFAULT gen_random_uuid(),staff_id uuid REFERENCES credit.demo_principal(principal_id),reason text,
 agreed_at timestamptz,applied_at timestamptz,created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
 CHECK(new_maturity=(old_maturity+interval '1 year')::date),CHECK(status NOT IN('APPROVED','AGREED','APPLIED') OR(annual_rate IS NOT NULL AND staff_id IS NOT NULL)),
 CHECK((status='APPLIED')=(applied_at IS NOT NULL))
);
CREATE UNIQUE INDEX uq_open_extension ON credit.contract_extension(contract_id) WHERE status IN('REQUESTED','APPROVED','AGREED');
CREATE TABLE credit.extension_otp(
 challenge_id uuid PRIMARY KEY,extension_id uuid NOT NULL REFERENCES credit.contract_extension(extension_id),conditions_version uuid NOT NULL,
 verifier text NOT NULL CHECK(verifier ~ '^[0-9a-f]{64}$'),issued_at timestamptz NOT NULL DEFAULT clock_timestamp(),expires_at timestamptz NOT NULL,
 failures integer NOT NULL DEFAULT 0 CHECK(failures BETWEEN 0 AND 5),verified_at timestamptz,consumed_at timestamptz,
 CHECK(consumed_at IS NULL OR verified_at IS NOT NULL)
);
CREATE INDEX ix_extension_otp ON credit.extension_otp(extension_id,issued_at DESC);
CREATE TABLE credit.contract_closure(
 contract_id uuid PRIMARY KEY REFERENCES credit.loan_contract(contract_id),requested_date date NOT NULL,requested_at timestamptz NOT NULL DEFAULT clock_timestamp(),
 status text NOT NULL CHECK(status IN('REQUESTED','CLOSED')),closed_at timestamptz,discarded_fraction numeric,
 CHECK((status='CLOSED')=(closed_at IS NOT NULL))
);
CREATE TABLE credit.delinquency_episode(
 episode_id uuid PRIMARY KEY DEFAULT gen_random_uuid(),contract_id uuid NOT NULL REFERENCES credit.loan_contract(contract_id),
 started_on date NOT NULL,resolved_at timestamptz,normal_unpaid numeric NOT NULL,overdue_unpaid numeric NOT NULL,matured_principal numeric NOT NULL,
 updated_at timestamptz NOT NULL DEFAULT clock_timestamp()
);
CREATE UNIQUE INDEX uq_open_delinquency ON credit.delinquency_episode(contract_id) WHERE resolved_at IS NULL;
CREATE TABLE credit.finance_notification(
 notification_id uuid PRIMARY KEY DEFAULT gen_random_uuid(),contract_id uuid NOT NULL REFERENCES credit.loan_contract(contract_id),
 business_date date NOT NULL,kind text NOT NULL,reference_date date NOT NULL,created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
 UNIQUE(contract_id,kind,reference_date)
);
CREATE FUNCTION credit.effective_maturity(cid uuid) RETURNS date LANGUAGE sql STABLE AS $$
 SELECT coalesce((SELECT max(new_maturity) FROM credit.contract_extension WHERE contract_id=cid AND status='APPLIED'),(SELECT maturity_date FROM credit.loan_contract WHERE contract_id=cid))
$$;
CREATE FUNCTION credit.request_extension(actor uuid,cid uuid) RETURNS SETOF credit.contract_extension LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
DECLARE c credit.loan_contract%ROWTYPE;m date;e credit.contract_extension%ROWTYPE;
BEGIN
 SELECT * INTO c FROM credit.loan_contract WHERE contract_id=cid FOR UPDATE;m:=credit.effective_maturity(cid);
 IF c.member_id IS DISTINCT FROM actor THEN RAISE EXCEPTION 'CREDIT_FORBIDDEN';END IF;
 IF c.status<>'ACTIVE' OR m<=(clock_timestamp() AT TIME ZONE 'Asia/Seoul')::date OR EXISTS(SELECT 1 FROM credit.contract_closure WHERE contract_id=cid) THEN RAISE EXCEPTION 'CREDIT_EXTENSION_NOT_ELIGIBLE';END IF;
 PERFORM credit.require_finance_ready(cid);PERFORM credit.require_workflow_eligibility(actor);
 IF EXISTS(SELECT 1 FROM credit.invoice_balance WHERE contract_id=cid AND collection_authorized AND effective_due<(clock_timestamp() AT TIME ZONE 'Asia/Seoul')::date AND normal_unpaid+overdue_unpaid>0) THEN RAISE EXCEPTION 'CREDIT_DELINQUENT';END IF;
 INSERT INTO credit.contract_extension(contract_id,member_id,status,old_maturity,new_maturity) VALUES(cid,actor,'REQUESTED',m,(m+interval '1 year')::date) RETURNING * INTO e;RETURN NEXT e;
END $$;
CREATE FUNCTION credit.decide_extension(actor uuid,eid uuid,yes boolean,rate numeric,why text) RETURNS SETOF credit.contract_extension LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
DECLARE e credit.contract_extension%ROWTYPE;
BEGIN
 IF NOT EXISTS(SELECT 1 FROM credit.demo_principal WHERE principal_id=actor AND role='STAFF' AND can_approve) THEN RAISE EXCEPTION 'CREDIT_FORBIDDEN';END IF;
 SELECT * INTO e FROM credit.contract_extension WHERE extension_id=eid FOR UPDATE;
 IF e.extension_id IS NULL OR e.status<>'REQUESTED' OR yes IS NULL OR why IS NULL OR length(btrim(why)) NOT BETWEEN 1 AND 1000 OR(yes AND rate IS NULL) THEN RAISE EXCEPTION 'CREDIT_EXTENSION_STATE_CONFLICT';END IF;
 UPDATE credit.contract_extension SET status=CASE WHEN yes THEN 'APPROVED' ELSE 'REJECTED' END,annual_rate=CASE WHEN yes THEN rate END,staff_id=actor,reason=why WHERE extension_id=eid RETURNING * INTO e;RETURN NEXT e;
END $$;
CREATE FUNCTION credit.consent_extension(actor uuid,eid uuid,cv uuid) RETURNS void LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
BEGIN
 UPDATE credit.contract_extension SET status='AGREED',agreed_at=coalesce(agreed_at,clock_timestamp()) WHERE extension_id=eid AND member_id=actor AND conditions_version=cv AND status IN('APPROVED','AGREED');
 IF NOT FOUND THEN RAISE EXCEPTION 'CREDIT_TERMS_CHANGED';END IF;
END $$;
CREATE FUNCTION credit.issue_extension_otp(actor uuid,eid uuid,cid uuid,hash text) RETURNS timestamptz LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
DECLARE e credit.contract_extension%ROWTYPE;t timestamptz;
BEGIN
 SELECT * INTO e FROM credit.contract_extension WHERE extension_id=eid FOR UPDATE;t:=clock_timestamp();
 IF e.member_id IS DISTINCT FROM actor OR e.status<>'AGREED' THEN RAISE EXCEPTION 'CREDIT_FORBIDDEN';END IF;
 IF EXISTS(SELECT 1 FROM credit.extension_otp WHERE extension_id=eid AND t-issued_at<interval '30 seconds') THEN RAISE EXCEPTION 'CREDIT_OTP_RESEND_LIMIT';END IF;
 INSERT INTO credit.extension_otp VALUES(cid,eid,e.conditions_version,hash,t,t+interval '5 minutes',0,NULL,NULL);RETURN t+interval '5 minutes';
END $$;
CREATE FUNCTION credit.verify_extension_otp(actor uuid,eid uuid,cid uuid,hash text) RETURNS text LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
DECLARE e credit.contract_extension%ROWTYPE;o credit.extension_otp%ROWTYPE;
BEGIN
 SELECT * INTO e FROM credit.contract_extension WHERE extension_id=eid FOR UPDATE;
 IF e.member_id IS DISTINCT FROM actor OR e.status<>'AGREED' THEN RAISE EXCEPTION 'CREDIT_FORBIDDEN';END IF;
 SELECT * INTO o FROM credit.extension_otp WHERE challenge_id=cid AND extension_id=eid FOR UPDATE;
 IF o.challenge_id IS NULL OR o.conditions_version<>e.conditions_version OR o.consumed_at IS NOT NULL OR cid IS DISTINCT FROM(SELECT challenge_id FROM credit.extension_otp WHERE extension_id=eid ORDER BY issued_at DESC LIMIT 1) THEN RETURN 'OTP_REQUIRED';END IF;
 IF clock_timestamp()>=o.expires_at THEN RETURN 'OTP_EXPIRED';END IF;
 IF o.failures>=5 THEN RETURN 'OTP_LOCKED';END IF;
 IF NOT credit.same_otp_verifier(hash,o.verifier) THEN UPDATE credit.extension_otp SET failures=failures+1 WHERE challenge_id=cid;RETURN 'OTP_INVALID';END IF;
 UPDATE credit.extension_otp SET verified_at=coalesce(verified_at,clock_timestamp()) WHERE challenge_id=cid;RETURN 'VERIFIED';
END $$;
CREATE FUNCTION credit.apply_extension(actor uuid,eid uuid,cv uuid,cid uuid) RETURNS SETOF credit.contract_extension LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
DECLARE e credit.contract_extension%ROWTYPE;o credit.extension_otp%ROWTYPE;
BEGIN
 SELECT * INTO e FROM credit.contract_extension WHERE extension_id=eid FOR UPDATE;
 IF e.member_id IS DISTINCT FROM actor OR e.conditions_version IS DISTINCT FROM cv THEN RAISE EXCEPTION 'CREDIT_FORBIDDEN';END IF;
 SELECT * INTO o FROM credit.extension_otp WHERE challenge_id=cid AND extension_id=eid FOR UPDATE;
 IF e.status='APPLIED' AND o.consumed_at IS NOT NULL THEN RETURN NEXT e;RETURN;END IF;
 PERFORM contract_id FROM credit.loan_contract WHERE contract_id=e.contract_id AND status='ACTIVE' FOR UPDATE;
 IF NOT FOUND OR e.status<>'AGREED' OR e.old_maturity<>credit.effective_maturity(e.contract_id) OR e.old_maturity<=(clock_timestamp() AT TIME ZONE 'Asia/Seoul')::date THEN RAISE EXCEPTION 'CREDIT_EXTENSION_NOT_ELIGIBLE';END IF;
 IF o.challenge_id IS NULL OR o.verified_at IS NULL OR o.consumed_at IS NOT NULL OR o.failures>=5 OR clock_timestamp()>=o.expires_at
 OR cid IS DISTINCT FROM(SELECT challenge_id FROM credit.extension_otp WHERE extension_id=eid ORDER BY issued_at DESC LIMIT 1) THEN RAISE EXCEPTION 'CREDIT_OTP_REQUIRED';END IF;
 PERFORM credit.require_finance_ready(e.contract_id);PERFORM credit.require_workflow_eligibility(actor);
 IF EXISTS(SELECT 1 FROM credit.invoice_balance WHERE contract_id=e.contract_id AND collection_authorized AND effective_due<(clock_timestamp() AT TIME ZONE 'Asia/Seoul')::date AND normal_unpaid+overdue_unpaid>0) THEN RAISE EXCEPTION 'CREDIT_DELINQUENT';END IF;
 UPDATE credit.extension_otp SET consumed_at=clock_timestamp() WHERE challenge_id=cid;
 INSERT INTO credit.contract_rate_history(contract_id,effective_date,annual_rate,source,reason) VALUES(e.contract_id,e.old_maturity,e.annual_rate,'LEGACY_TOTAL','Extension approved total; component breakdown unavailable');
 UPDATE credit.contract_extension SET status='APPLIED',applied_at=clock_timestamp() WHERE extension_id=eid RETURNING * INTO e;RETURN NEXT e;
END $$;
CREATE FUNCTION credit.request_closure(actor uuid,cid uuid) RETURNS void LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
DECLARE c credit.loan_contract%ROWTYPE;
BEGIN
 SELECT * INTO c FROM credit.loan_contract WHERE contract_id=cid FOR UPDATE;
 IF c.member_id IS DISTINCT FROM actor THEN RAISE EXCEPTION 'CREDIT_FORBIDDEN';END IF;
 IF c.used_principal<>0 OR EXISTS(SELECT 1 FROM credit.contract_extension WHERE contract_id=cid AND status IN('REQUESTED','APPROVED','AGREED')) THEN RAISE EXCEPTION 'CREDIT_CLOSURE_OBLIGATIONS';END IF;
 PERFORM credit.require_finance_ready(cid);
 INSERT INTO credit.contract_closure(contract_id,requested_date,status) VALUES(cid,(clock_timestamp() AT TIME ZONE 'Asia/Seoul')::date,'REQUESTED') ON CONFLICT DO NOTHING;
END $$;
CREATE FUNCTION credit.complete_closure(cid uuid) RETURNS void LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
DECLARE c credit.loan_contract%ROWTYPE;r credit.contract_closure%ROWTYPE;fraction numeric;
BEGIN
 SELECT * INTO c FROM credit.loan_contract WHERE contract_id=cid FOR UPDATE;SELECT * INTO r FROM credit.contract_closure WHERE contract_id=cid FOR UPDATE;
 IF r.status='CLOSED' THEN RETURN;END IF;
 IF r.contract_id IS NULL OR c.used_principal<>0 OR NOT EXISTS(SELECT 1 FROM credit.interest_invoice WHERE contract_id=cid AND period_end=r.requested_date+1)
 OR EXISTS(SELECT 1 FROM credit.invoice_balance WHERE contract_id=cid AND normal_unpaid+overdue_unpaid>0) THEN RAISE EXCEPTION 'CREDIT_CLOSURE_OBLIGATIONS';END IF;
 SELECT normal_carry_out+overdue_carry_out INTO fraction FROM credit.interest_invoice WHERE contract_id=cid ORDER BY period_end DESC LIMIT 1;
 UPDATE credit.contract_closure SET status='CLOSED',closed_at=clock_timestamp(),discarded_fraction=fraction WHERE contract_id=cid;
 UPDATE credit.loan_contract SET status='CLOSED',version=version+1,updated_at=clock_timestamp() WHERE contract_id=cid;
END $$;
CREATE FUNCTION credit.refresh_delinquency(cid uuid) RETURNS void LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
DECLARE today date:=(clock_timestamp() AT TIME ZONE 'Asia/Seoul')::date;n numeric;o numeric;p numeric;start_d date;
BEGIN
 PERFORM contract_id FROM credit.loan_contract WHERE contract_id=cid FOR UPDATE;
 SELECT coalesce(sum(normal_unpaid),0),coalesce(sum(overdue_unpaid),0),min(effective_due+1) FILTER(WHERE normal_unpaid+overdue_unpaid>0) INTO n,o,start_d
 FROM credit.invoice_balance WHERE contract_id=cid AND collection_authorized AND effective_due<today;
 SELECT CASE WHEN credit.effective_maturity(cid)<today THEN used_principal ELSE 0 END INTO p FROM credit.loan_contract WHERE contract_id=cid;
 IF p>0 THEN start_d:=least(coalesce(start_d,credit.effective_maturity(cid)+1),credit.effective_maturity(cid)+1);END IF;
 IF n+o+p=0 THEN UPDATE credit.delinquency_episode SET resolved_at=clock_timestamp(),normal_unpaid=0,overdue_unpaid=0,matured_principal=0,updated_at=clock_timestamp() WHERE contract_id=cid AND resolved_at IS NULL;
 ELSE
  UPDATE credit.delinquency_episode SET normal_unpaid=n,overdue_unpaid=o,matured_principal=p,updated_at=clock_timestamp() WHERE contract_id=cid AND resolved_at IS NULL;
  IF NOT FOUND THEN INSERT INTO credit.delinquency_episode(contract_id,started_on,normal_unpaid,overdue_unpaid,matured_principal) VALUES(cid,start_d,n,o,p);END IF;
 END IF;
END $$;
CREATE FUNCTION credit.guard_finance_account_line() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 IF current_user NOT IN('fink_credit_migrator','credit_owner') AND EXISTS(SELECT 1 FROM credit.contract_payout p JOIN credit.finance_enrollment f USING(contract_id) WHERE p.deposit_ledger_account_id=NEW.ledger_account_id)
 THEN RAISE EXCEPTION 'CREDIT_PAYMENT_WRITE_FORBIDDEN';END IF;RETURN NEW;
END $$;
CREATE TRIGGER zzz_finance_deposit BEFORE INSERT OR UPDATE ON credit.journal_line FOR EACH ROW EXECUTE FUNCTION credit.guard_finance_account_line();
CREATE FUNCTION credit.guard_interest_income() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 IF OLD.code IN('CREDIT_NORMAL_INTEREST','CREDIT_OVERDUE_INTEREST') THEN RAISE EXCEPTION 'CREDIT_INTEREST_ACCOUNT_IMMUTABLE';END IF;
 IF TG_OP='DELETE' THEN RETURN OLD;END IF;RETURN NEW;
END $$;
CREATE TRIGGER tr_interest_income BEFORE UPDATE OR DELETE ON credit.ledger_account FOR EACH ROW EXECUTE FUNCTION credit.guard_interest_income();
REVOKE ALL ON credit.contract_extension,credit.extension_otp,credit.contract_closure,credit.delinquency_episode,credit.finance_notification FROM PUBLIC,fink_credit_app;
GRANT SELECT ON credit.contract_extension,credit.contract_closure,credit.delinquency_episode,credit.finance_notification TO fink_credit_app;
REVOKE ALL ON FUNCTION credit.effective_maturity(uuid),credit.request_extension(uuid,uuid),credit.decide_extension(uuid,uuid,boolean,numeric,text),credit.consent_extension(uuid,uuid,uuid),credit.issue_extension_otp(uuid,uuid,uuid,text),credit.verify_extension_otp(uuid,uuid,uuid,text),credit.apply_extension(uuid,uuid,uuid,uuid),credit.request_closure(uuid,uuid),credit.complete_closure(uuid),credit.refresh_delinquency(uuid),credit.guard_finance_account_line(),credit.guard_interest_income() FROM PUBLIC;
GRANT EXECUTE ON FUNCTION credit.effective_maturity(uuid),credit.request_extension(uuid,uuid),credit.decide_extension(uuid,uuid,boolean,numeric,text),credit.consent_extension(uuid,uuid,uuid),credit.issue_extension_otp(uuid,uuid,uuid,text),credit.verify_extension_otp(uuid,uuid,uuid,text),credit.apply_extension(uuid,uuid,uuid,uuid),credit.request_closure(uuid,uuid),credit.complete_closure(uuid),credit.refresh_delinquency(uuid) TO fink_credit_app;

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
    IF EXISTS(SELECT 1 FROM credit.contract_closure WHERE contract_id=c.contract_id) THEN RAISE EXCEPTION 'CREDIT_CLOSING';END IF;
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
    IF day<c.start_date OR day>=credit.effective_maturity(c.contract_id) THEN RAISE EXCEPTION 'CREDIT_OUTSIDE_CONTRACT_TERM'; END IF;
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


CREATE OR REPLACE FUNCTION credit.record_daily_interest(cid uuid,d date,java_amount numeric)
RETURNS SETOF credit.daily_interest LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
DECLARE c credit.loan_contract%ROWTYPE; principal numeric; r numeric; days integer; kind text; expected numeric;
BEGIN
 SELECT * INTO c FROM credit.loan_contract WHERE contract_id=cid FOR UPDATE;
 IF NOT FOUND THEN RAISE EXCEPTION 'CREDIT_CONTRACT_NOT_FOUND'; END IF;
 IF EXISTS(SELECT 1 FROM credit.daily_interest WHERE contract_id=cid AND business_date=d) THEN
  RETURN QUERY SELECT * FROM credit.daily_interest WHERE contract_id=cid AND business_date=d; RETURN;
 END IF;
 IF EXISTS(SELECT 1 FROM credit.contract_closure WHERE contract_id=cid AND requested_date<d) THEN RAISE EXCEPTION 'CREDIT_INTEREST_DATE_REJECTED';END IF;
 IF d IS NULL OR d<c.start_date OR d>=(clock_timestamp() AT TIME ZONE 'Asia/Seoul')::date OR c.status<>'ACTIVE'
 THEN RAISE EXCEPTION 'CREDIT_INTEREST_DATE_REJECTED'; END IF;
 SELECT coalesce(sum(l.debit-l.credit),0) INTO principal FROM credit.journal_line l JOIN credit.journal j USING(journal_id)
 WHERE l.ledger_account_id=c.principal_ledger_account_id AND j.status='POSTED'
 AND j.occurred_at<((d+1)::timestamp AT TIME ZONE 'Asia/Seoul');
 SELECT annual_rate INTO r FROM credit.contract_rate_history WHERE contract_id=cid AND effective_date<=d ORDER BY effective_date DESC LIMIT 1;
 IF r IS NULL THEN RAISE EXCEPTION 'CREDIT_RATE_HISTORY_MISSING'; END IF;
 kind:='NORMAL';
 IF d>credit.effective_maturity(cid) THEN r:=least(r+.03,.15); kind:='OVERDUE_PRINCIPAL'; END IF;
 days:=extract(doy FROM make_date(extract(year FROM d)::int,12,31));
 expected:=credit.interest_half_even(principal,r,days);
 IF java_amount IS DISTINCT FROM expected THEN RAISE EXCEPTION 'CREDIT_INTEREST_CALCULATION_MISMATCH'; END IF;
 INSERT INTO credit.daily_interest VALUES(cid,d,principal,r,kind,days,expected,clock_timestamp());
 RETURN QUERY SELECT * FROM credit.daily_interest WHERE contract_id=cid AND business_date=d;
END $$;

CREATE OR REPLACE FUNCTION credit.finalize_interest_invoice(cid uuid,d date)
RETURNS SETOF credit.interest_invoice LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
DECLARE c credit.loan_contract%ROWTYPE; prev credit.interest_invoice%ROWTYPE; inv credit.interest_invoice%ROWTYPE;
 start_d date; next_d date; n numeric; o numeric; nc numeric; oc numeric; t timestamptz; today date;
BEGIN
 SELECT * INTO c FROM credit.loan_contract WHERE contract_id=cid FOR UPDATE;
 IF NOT FOUND THEN RAISE EXCEPTION 'CREDIT_CONTRACT_NOT_FOUND'; END IF;
 IF EXISTS(SELECT 1 FROM credit.interest_invoice WHERE contract_id=cid AND due_date=d) THEN
  RETURN QUERY SELECT * FROM credit.interest_invoice WHERE contract_id=cid AND due_date=d; RETURN;
 END IF;
 SELECT * INTO prev FROM credit.interest_invoice WHERE contract_id=cid ORDER BY period_end DESC LIMIT 1;
 start_d:=coalesce(prev.period_end,c.start_date); nc:=coalesce(prev.normal_carry_out,0); oc:=coalesce(prev.overdue_carry_out,0);
 next_d:=make_date(extract(year FROM start_d)::int,extract(month FROM start_d)::int,c.payment_day);
 IF next_d<=start_d THEN next_d:=(next_d+interval '1 month')::date; END IF;
 IF start_d<=credit.effective_maturity(cid) AND next_d>credit.effective_maturity(cid)+1 THEN next_d:=credit.effective_maturity(cid)+1; END IF;
 SELECT least(next_d,coalesce((SELECT requested_date+1 FROM credit.contract_closure WHERE contract_id=cid),next_d)) INTO next_d;
 t:=clock_timestamp();today:=(t AT TIME ZONE 'Asia/Seoul')::date;
 IF c.status<>'ACTIVE' OR d IS DISTINCT FROM next_d OR d>today OR(d=today AND (t AT TIME ZONE 'Asia/Seoul')::time<time '00:10')
 THEN RAISE EXCEPTION 'CREDIT_INVOICE_NOT_READY'; END IF;
 IF EXISTS(SELECT 1 FROM generate_series(start_d::timestamp,(d-1)::timestamp,interval '1 day') days
  WHERE NOT EXISTS(SELECT 1 FROM credit.daily_interest i WHERE i.contract_id=cid AND i.business_date=days::date))
 THEN RAISE EXCEPTION 'CREDIT_BILLING_BLOCKED'; END IF;
 SELECT coalesce(sum(amount) FILTER(WHERE interest_kind='NORMAL'),0),coalesce(sum(amount) FILTER(WHERE interest_kind='OVERDUE_PRINCIPAL'),0)
 INTO n,o FROM credit.daily_interest WHERE contract_id=cid AND business_date>=start_d AND business_date<d;
 INSERT INTO credit.interest_invoice(contract_id,due_date,period_start,period_end,normal_accrued,overdue_accrued,
  normal_carry_in,overdue_carry_in,normal_due,overdue_due,normal_carry_out,overdue_carry_out,collection_state,finalized_at,rounding_policy)
 VALUES(cid,d,start_d,d,n,o,nc,oc,trunc(n+nc+o+oc)-least(trunc(n+nc+o+oc),ceil(o+oc)),least(trunc(n+nc+o+oc),ceil(o+oc)),n+nc+o+oc-trunc(n+nc+o+oc),0,
  CASE WHEN today>d THEN 'LATE_BILLING_REVIEW' ELSE 'READY' END,t,'TOTAL_ONCE') RETURNING * INTO inv;
 INSERT INTO credit.invoice_accrual SELECT inv.invoice_id,cid,business_date FROM credit.daily_interest
 WHERE contract_id=cid AND business_date>=start_d AND business_date<d;
 RETURN NEXT inv;
END $$;

CREATE OR REPLACE FUNCTION credit.schedule_contract_rate(actor uuid,cid uuid,d date,b numeric,s numeric,p numeric,why text)
RETURNS void LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
DECLARE c credit.loan_contract%ROWTYPE; months integer; today date:=(clock_timestamp() AT TIME ZONE 'Asia/Seoul')::date;
BEGIN
 IF NOT EXISTS(SELECT 1 FROM credit.demo_principal WHERE principal_id=actor AND role='STAFF' AND can_approve) THEN RAISE EXCEPTION 'CREDIT_FORBIDDEN'; END IF;
 SELECT * INTO c FROM credit.loan_contract WHERE contract_id=cid FOR UPDATE;
 IF NOT FOUND THEN RAISE EXCEPTION 'CREDIT_CONTRACT_NOT_FOUND'; END IF;
 months:=(extract(year FROM d)::int-extract(year FROM c.start_date)::int)*12+extract(month FROM d)::int-extract(month FROM c.start_date)::int;
 IF c.status<>'ACTIVE' OR d IS NULL OR d<today OR d>=credit.effective_maturity(cid) OR months<6
 OR NOT ((mod(months,6)=0 AND d=(c.start_date+make_interval(months=>months))::date) OR (d=today AND d>=(c.start_date+make_interval(months=>(months/6)*6))::date))
 OR EXISTS(SELECT 1 FROM credit.contract_rate_history WHERE contract_id=cid AND effective_date>=(c.start_date+make_interval(months=>(months/6)*6))::date AND effective_date<(c.start_date+make_interval(months=>((months/6)+1)*6))::date) OR EXISTS(SELECT 1 FROM credit.daily_interest WHERE contract_id=cid AND business_date>=d)
 THEN RAISE EXCEPTION 'CREDIT_RATE_DATE_REJECTED'; END IF;
 INSERT INTO credit.contract_rate_history VALUES(cid,d,b,s,p,b+s-p,'STAFF_COMPONENTS',why,actor,clock_timestamp());
END $$;
