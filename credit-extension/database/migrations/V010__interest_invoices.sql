DO $$ BEGIN
 IF current_database()<>'fink_credit_dev' OR current_user<>'fink_credit_migrator'
 OR inet_server_port()<>15432 OR host(inet_server_addr())<>'127.0.0.1'
 OR NOT EXISTS(SELECT 1 FROM credit_guard.environment_marker WHERE singleton AND project_code='credit-extension-dev-v1')
 THEN RAISE EXCEPTION 'CREDIT_DATABASE_IDENTITY_REJECTED'; END IF;
END $$;
CREATE TABLE credit.interest_invoice(
 invoice_id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
 contract_id uuid NOT NULL REFERENCES credit.loan_contract(contract_id),
 due_date date NOT NULL CHECK(isfinite(due_date)),
 period_start date NOT NULL,period_end date NOT NULL,
 normal_accrued numeric NOT NULL CHECK(normal_accrued>=0),
 overdue_accrued numeric NOT NULL CHECK(overdue_accrued>=0),
 normal_carry_in numeric NOT NULL CHECK(normal_carry_in>=0 AND normal_carry_in<1),
 overdue_carry_in numeric NOT NULL CHECK(overdue_carry_in>=0 AND overdue_carry_in<1),
 normal_due numeric NOT NULL CHECK(normal_due>=0 AND normal_due=trunc(normal_due)),
 overdue_due numeric NOT NULL CHECK(overdue_due>=0 AND overdue_due=trunc(overdue_due)),
 normal_carry_out numeric NOT NULL CHECK(normal_carry_out>=0 AND normal_carry_out<1),
 overdue_carry_out numeric NOT NULL CHECK(overdue_carry_out>=0 AND overdue_carry_out<1),
 collection_state text NOT NULL CHECK(collection_state IN('READY','LATE_BILLING_REVIEW')),
 finalized_at timestamptz NOT NULL DEFAULT clock_timestamp(),
 UNIQUE(contract_id,due_date), CHECK(period_start<period_end AND period_end=due_date),
 CHECK(normal_accrued+normal_carry_in=normal_due+normal_carry_out),
 CHECK(overdue_accrued+overdue_carry_in=overdue_due+overdue_carry_out)
);
CREATE TABLE credit.invoice_accrual(
 invoice_id uuid NOT NULL REFERENCES credit.interest_invoice(invoice_id),
 contract_id uuid NOT NULL,business_date date NOT NULL,
 PRIMARY KEY(contract_id,business_date),
 FOREIGN KEY(contract_id,business_date) REFERENCES credit.daily_interest(contract_id,business_date)
);
CREATE INDEX ix_invoice_accrual_invoice ON credit.invoice_accrual(invoice_id);
CREATE TRIGGER tr_invoice_immutable BEFORE UPDATE OR DELETE ON credit.interest_invoice FOR EACH ROW EXECUTE FUNCTION credit.immutable_workflow_history();
CREATE TRIGGER tr_invoice_accrual_immutable BEFORE UPDATE OR DELETE ON credit.invoice_accrual FOR EACH ROW EXECUTE FUNCTION credit.immutable_workflow_history();
CREATE FUNCTION credit.finalize_interest_invoice(cid uuid,d date)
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
 IF start_d<=c.maturity_date AND next_d>c.maturity_date+1 THEN next_d:=c.maturity_date+1; END IF;
 t:=clock_timestamp();today:=(t AT TIME ZONE 'Asia/Seoul')::date;
 IF c.status<>'ACTIVE' OR d IS DISTINCT FROM next_d OR d>today OR(d=today AND (t AT TIME ZONE 'Asia/Seoul')::time<time '00:10')
 THEN RAISE EXCEPTION 'CREDIT_INVOICE_NOT_READY'; END IF;
 IF EXISTS(SELECT 1 FROM generate_series(start_d::timestamp,(d-1)::timestamp,interval '1 day') days
  WHERE NOT EXISTS(SELECT 1 FROM credit.daily_interest i WHERE i.contract_id=cid AND i.business_date=days::date))
 THEN RAISE EXCEPTION 'CREDIT_BILLING_BLOCKED'; END IF;
 SELECT coalesce(sum(amount) FILTER(WHERE interest_kind='NORMAL'),0),coalesce(sum(amount) FILTER(WHERE interest_kind='OVERDUE_PRINCIPAL'),0)
 INTO n,o FROM credit.daily_interest WHERE contract_id=cid AND business_date>=start_d AND business_date<d;
 INSERT INTO credit.interest_invoice(contract_id,due_date,period_start,period_end,normal_accrued,overdue_accrued,
  normal_carry_in,overdue_carry_in,normal_due,overdue_due,normal_carry_out,overdue_carry_out,collection_state,finalized_at)
 VALUES(cid,d,start_d,d,n,o,nc,oc,trunc(n+nc),trunc(o+oc),n+nc-trunc(n+nc),o+oc-trunc(o+oc),
  CASE WHEN today>d THEN 'LATE_BILLING_REVIEW' ELSE 'READY' END,t) RETURNING * INTO inv;
 INSERT INTO credit.invoice_accrual SELECT inv.invoice_id,cid,business_date FROM credit.daily_interest
 WHERE contract_id=cid AND business_date>=start_d AND business_date<d;
 RETURN NEXT inv;
END $$;
REVOKE ALL ON credit.interest_invoice,credit.invoice_accrual FROM PUBLIC,fink_credit_app;
GRANT SELECT ON credit.interest_invoice,credit.invoice_accrual TO fink_credit_app;
REVOKE ALL ON FUNCTION credit.finalize_interest_invoice(uuid,date) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION credit.finalize_interest_invoice(uuid,date) TO fink_credit_app;
