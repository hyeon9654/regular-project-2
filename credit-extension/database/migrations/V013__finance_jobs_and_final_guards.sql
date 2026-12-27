DO $$ BEGIN
 IF current_database()<>'fink_credit_dev' OR current_user<>'fink_credit_migrator' OR inet_server_port()<>15432 OR host(inet_server_addr())<>'127.0.0.1'
 OR NOT EXISTS(SELECT 1 FROM credit_guard.environment_marker WHERE singleton AND project_code='credit-extension-dev-v1') THEN RAISE EXCEPTION 'CREDIT_DATABASE_IDENTITY_REJECTED';END IF;
END $$;
CREATE OR REPLACE FUNCTION credit.guard_interest_income() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 IF OLD.code IN('CREDIT_NORMAL_INTEREST','CREDIT_OVERDUE_INTEREST') AND NOT(TG_OP='UPDATE' AND NEW IS NOT DISTINCT FROM OLD) THEN RAISE EXCEPTION 'CREDIT_INTEREST_ACCOUNT_IMMUTABLE';END IF;
 IF TG_OP='DELETE' THEN RETURN OLD;END IF;RETURN NEW;
END $$;
CREATE FUNCTION credit.guard_finance_closure() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 IF NEW.status='CLOSED' AND OLD.status<>'CLOSED' AND EXISTS(SELECT 1 FROM credit.finance_enrollment WHERE contract_id=OLD.contract_id)
 AND (current_user<>'fink_credit_migrator' OR NOT EXISTS(SELECT 1 FROM credit.contract_closure WHERE contract_id=OLD.contract_id AND status='CLOSED')) THEN RAISE EXCEPTION 'CREDIT_CLOSURE_OBLIGATIONS';END IF;RETURN NEW;
END $$;
CREATE TRIGGER tr_finance_closure BEFORE UPDATE ON credit.loan_contract FOR EACH ROW EXECUTE FUNCTION credit.guard_finance_closure();
CREATE TABLE credit.finance_job(
 contract_id uuid NOT NULL REFERENCES credit.finance_enrollment(contract_id),business_date date NOT NULL,job_type text NOT NULL CHECK(job_type IN('RECOVER','AUTO','STATE')),
 status text NOT NULL CHECK(status IN('RUNNING','SUCCEEDED','FAILED','BLOCKED')),attempts integer NOT NULL CHECK(attempts BETWEEN 1 AND 3),
 lease_token uuid NOT NULL,lease_until timestamptz NOT NULL,error_code text,started_at timestamptz NOT NULL,finished_at timestamptz,
 PRIMARY KEY(contract_id,business_date,job_type)
);
CREATE FUNCTION credit.claim_finance_job(cid uuid,d date,typ text,tok uuid) RETURNS boolean LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
DECLARE j credit.finance_job%ROWTYPE;t timestamptz:=clock_timestamp();
BEGIN
 INSERT INTO credit.finance_job VALUES(cid,d,typ,'RUNNING',1,tok,t+interval '2 minutes',NULL,t,NULL) ON CONFLICT DO NOTHING;
 SELECT * INTO j FROM credit.finance_job WHERE contract_id=cid AND business_date=d AND job_type=typ FOR UPDATE SKIP LOCKED;
 IF j.contract_id IS NULL THEN RETURN false;END IF;
 IF j.lease_token=tok THEN RETURN true;END IF;
 IF j.status IN('SUCCEEDED','BLOCKED') OR j.attempts>=3 OR j.lease_until>t THEN RETURN false;END IF;
 UPDATE credit.finance_job SET status='RUNNING',attempts=attempts+1,lease_token=tok,lease_until=t+interval '2 minutes',error_code=NULL,started_at=t,finished_at=NULL WHERE contract_id=cid AND business_date=d AND job_type=typ;RETURN true;
END $$;
CREATE FUNCTION credit.finish_finance_job(cid uuid,d date,typ text,tok uuid,outcome text,err text) RETURNS void LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
BEGIN
 IF outcome NOT IN('SUCCEEDED','FAILED','BLOCKED') OR(err IS NOT NULL AND err !~ '^[A-Z0-9_]{1,80}$') THEN RAISE EXCEPTION 'CREDIT_INVALID_INPUT';END IF;
 UPDATE credit.finance_job SET status=outcome,error_code=err,finished_at=clock_timestamp(),lease_until=clock_timestamp()+interval '1 minute' WHERE contract_id=cid AND business_date=d AND job_type=typ AND lease_token=tok AND status='RUNNING';
 IF NOT FOUND THEN RAISE EXCEPTION 'CREDIT_JOB_LEASE_LOST';END IF;
END $$;
CREATE FUNCTION credit.requeue_finance_job(actor uuid,cid uuid,d date,typ text) RETURNS void LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
BEGIN
 IF NOT EXISTS(SELECT 1 FROM credit.demo_principal WHERE principal_id=actor AND role='STAFF' AND can_approve) THEN RAISE EXCEPTION 'CREDIT_FORBIDDEN';END IF;
 UPDATE credit.finance_job SET status='FAILED',attempts=1,lease_until=clock_timestamp()-interval '1 second' WHERE contract_id=cid AND business_date=d AND job_type=typ AND status IN('FAILED','BLOCKED');
END $$;
CREATE FUNCTION credit.finance_notifications(cid uuid,d date) RETURNS void LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
DECLARE m date:=credit.effective_maturity(cid);start_d date;b date;n integer;
BEGIN
 FOR n IN SELECT unnest(ARRAY[30,7,1]) LOOP
  IF d>=m-n THEN INSERT INTO credit.finance_notification(contract_id,business_date,kind,reference_date) VALUES(cid,m-n,'MATURITY_'||n,m) ON CONFLICT DO NOTHING;END IF;
 END LOOP;
 SELECT start_date INTO start_d FROM credit.loan_contract WHERE contract_id=cid;
 FOR n IN 1..80 LOOP
  b:=(start_d+make_interval(months=>n*6))::date;EXIT WHEN b>=m OR b>d;
  IF NOT EXISTS(SELECT 1 FROM credit.contract_rate_history WHERE contract_id=cid AND effective_date>=b AND effective_date<(start_d+make_interval(months=>(n+1)*6))::date) THEN
   INSERT INTO credit.finance_notification(contract_id,business_date,kind,reference_date) VALUES(cid,b,'RATE_REVIEW',b) ON CONFLICT DO NOTHING;
  END IF;
 END LOOP;
END $$;
CREATE VIEW credit.finance_daily_features AS SELECT i.contract_id,i.business_date,i.closing_principal,c.agreed_limit,
 i.closing_principal/c.agreed_limit AS utilization,i.annual_rate,i.interest_kind,i.amount AS accrued_interest,
 (SELECT count(*) FROM credit.drawdown_operation o WHERE o.contract_id=i.contract_id AND (o.executed_at AT TIME ZONE 'Asia/Seoul')::date=i.business_date AND o.operation_kind='DRAWDOWN' AND status='SUCCEEDED') AS draw_count,
 (SELECT coalesce(sum(amount),0) FROM credit.drawdown_operation o WHERE o.contract_id=i.contract_id AND (o.executed_at AT TIME ZONE 'Asia/Seoul')::date=i.business_date AND o.operation_kind='REPAYMENT' AND status='SUCCEEDED') AS principal_repaid,
 credit.effective_maturity(c.contract_id)-i.business_date AS days_to_maturity
 FROM credit.daily_interest i JOIN credit.loan_contract c USING(contract_id);
REVOKE ALL ON credit.finance_job FROM PUBLIC,fink_credit_app;GRANT SELECT ON credit.finance_job,credit.finance_daily_features TO fink_credit_app;
REVOKE ALL ON FUNCTION credit.guard_finance_closure(),credit.claim_finance_job(uuid,date,text,uuid),credit.finish_finance_job(uuid,date,text,uuid,text,text),credit.requeue_finance_job(uuid,uuid,date,text),credit.finance_notifications(uuid,date) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION credit.claim_finance_job(uuid,date,text,uuid),credit.finish_finance_job(uuid,date,text,uuid,text,text),credit.requeue_finance_job(uuid,uuid,date,text),credit.finance_notifications(uuid,date) TO fink_credit_app;

CREATE OR REPLACE FUNCTION credit.check_finance_payment() RETURNS trigger LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
DECLARE oid uuid;p credit.finance_payment%ROWTYPE;dep uuid;n uuid;o uuid;j credit.journal%ROWTYPE;
BEGIN
 IF TG_TABLE_NAME='finance_payment' THEN oid:=NEW.payment_id;
 ELSIF TG_TABLE_NAME='invoice_allocation' THEN oid:=NEW.payment_id;
 ELSE SELECT operation_id INTO oid FROM credit.journal WHERE journal_id=NEW.journal_id; END IF;
 SELECT * INTO p FROM credit.finance_payment WHERE payment_id=oid;IF NOT FOUND THEN RETURN NULL;END IF;
 IF EXISTS(SELECT 1 FROM credit.invoice_allocation a JOIN credit.interest_invoice i USING(invoice_id) WHERE a.payment_id=oid AND i.contract_id<>p.contract_id) THEN RAISE EXCEPTION 'CREDIT_PAYMENT_INTEGRITY'; END IF;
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
  IF (SELECT count(*) FROM credit.journal_line WHERE journal_id=j.journal_id)<>1+(CASE WHEN p.normal_paid>0 THEN 1 ELSE 0 END)+(CASE WHEN p.overdue_paid>0 THEN 1 ELSE 0 END) OR EXISTS(SELECT 1 FROM credit.journal_line WHERE journal_id=j.journal_id AND ((ledger_account_id=dep AND credit<>0) OR (ledger_account_id IN(n,o) AND debit<>0))) THEN RAISE EXCEPTION 'CREDIT_PAYMENT_INTEGRITY'; END IF;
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
