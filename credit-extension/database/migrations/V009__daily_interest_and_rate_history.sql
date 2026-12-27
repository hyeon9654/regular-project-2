DO $$ BEGIN
 IF current_database()<>'fink_credit_dev' OR current_user<>'fink_credit_migrator'
 OR inet_server_port()<>15432 OR host(inet_server_addr())<>'127.0.0.1'
 OR NOT EXISTS(SELECT 1 FROM credit_guard.environment_marker WHERE singleton AND project_code='credit-extension-dev-v1')
 THEN RAISE EXCEPTION 'CREDIT_DATABASE_IDENTITY_REJECTED'; END IF;
END $$;
CREATE TABLE credit.contract_rate_history(
 contract_id uuid NOT NULL REFERENCES credit.loan_contract(contract_id),
 effective_date date NOT NULL CHECK(isfinite(effective_date)),
 base_rate numeric, spread_rate numeric, preference_rate numeric,
 annual_rate numeric NOT NULL CHECK(annual_rate BETWEEN 0 AND .12 AND annual_rate=trunc(annual_rate,12)),
 source text NOT NULL CHECK(source IN('LEGACY_TOTAL','STAFF_COMPONENTS')),
 reason text NOT NULL CHECK(length(btrim(reason)) BETWEEN 1 AND 1000),
 staff_id uuid REFERENCES credit.demo_principal(principal_id),
 recorded_at timestamptz NOT NULL DEFAULT clock_timestamp(),
 PRIMARY KEY(contract_id,effective_date),
 CHECK((source='LEGACY_TOTAL' AND base_rate IS NULL AND spread_rate IS NULL AND preference_rate IS NULL AND staff_id IS NULL)
 OR(source='STAFF_COMPONENTS' AND base_rate>=0 AND spread_rate>=0 AND preference_rate>=0
 AND base_rate IS NOT NULL AND spread_rate IS NOT NULL AND preference_rate IS NOT NULL
 AND annual_rate=base_rate+spread_rate-preference_rate AND staff_id IS NOT NULL))
);
INSERT INTO credit.contract_rate_history(contract_id,effective_date,annual_rate,source,reason)
 SELECT contract_id,start_date,annual_rate,'LEGACY_TOTAL','Original agreed total; component breakdown unavailable' FROM credit.loan_contract;
CREATE FUNCTION credit.seed_contract_rate() RETURNS trigger LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
BEGIN
 INSERT INTO credit.contract_rate_history(contract_id,effective_date,annual_rate,source,reason)
 VALUES(NEW.contract_id,NEW.start_date,NEW.annual_rate,'LEGACY_TOTAL','Initial agreed total; component breakdown unavailable');
 RETURN NEW;
END $$;
CREATE TRIGGER tr_initial_contract_rate AFTER INSERT ON credit.loan_contract FOR EACH ROW EXECUTE FUNCTION credit.seed_contract_rate();
CREATE TRIGGER tr_rate_history_immutable BEFORE UPDATE OR DELETE ON credit.contract_rate_history FOR EACH ROW EXECUTE FUNCTION credit.immutable_workflow_history();
CREATE TABLE credit.daily_interest(
 contract_id uuid NOT NULL REFERENCES credit.loan_contract(contract_id),
 business_date date NOT NULL CHECK(isfinite(business_date)),
 closing_principal numeric NOT NULL CHECK(closing_principal>=0 AND closing_principal=trunc(closing_principal)),
 annual_rate numeric NOT NULL CHECK(annual_rate BETWEEN 0 AND .15),
 interest_kind text NOT NULL CHECK(interest_kind IN('NORMAL','OVERDUE_PRINCIPAL')),
 year_days integer NOT NULL CHECK(year_days IN(365,366)),
 amount numeric NOT NULL CHECK(amount>=0 AND amount=trunc(amount,12)),
 recorded_at timestamptz NOT NULL DEFAULT clock_timestamp(),
 PRIMARY KEY(contract_id,business_date)
);
CREATE TRIGGER tr_daily_interest_immutable BEFORE UPDATE OR DELETE ON credit.daily_interest FOR EACH ROW EXECUTE FUNCTION credit.immutable_workflow_history();
-- Numeric half-even is explicit: PostgreSQL round() alone uses a different tie rule.
CREATE FUNCTION credit.interest_half_even(p numeric,r numeric,days integer) RETURNS numeric LANGUAGE plpgsql IMMUTABLE AS $$
DECLARE numerator numeric:=p*r*1000000000000; integral numeric; rem numeric;
BEGIN
 integral:=div(numerator,days); rem:=numerator-integral*days;
 IF rem*2>days OR(rem*2=days AND mod(integral,2)=1) THEN integral:=integral+1; END IF;
 RETURN integral*0.000000000001;
END $$;
CREATE FUNCTION credit.schedule_contract_rate(actor uuid,cid uuid,d date,b numeric,s numeric,p numeric,why text)
RETURNS void LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
DECLARE c credit.loan_contract%ROWTYPE; months integer; today date:=(clock_timestamp() AT TIME ZONE 'Asia/Seoul')::date;
BEGIN
 IF NOT EXISTS(SELECT 1 FROM credit.demo_principal WHERE principal_id=actor AND role='STAFF' AND can_approve) THEN RAISE EXCEPTION 'CREDIT_FORBIDDEN'; END IF;
 SELECT * INTO c FROM credit.loan_contract WHERE contract_id=cid FOR UPDATE;
 IF NOT FOUND THEN RAISE EXCEPTION 'CREDIT_CONTRACT_NOT_FOUND'; END IF;
 months:=(extract(year FROM d)::int-extract(year FROM c.start_date)::int)*12+extract(month FROM d)::int-extract(month FROM c.start_date)::int;
 IF c.status<>'ACTIVE' OR d IS NULL OR d<today OR d>=c.maturity_date OR months<=0 OR mod(months,6)<>0
 OR d<>(c.start_date+make_interval(months=>months))::date OR EXISTS(SELECT 1 FROM credit.daily_interest WHERE contract_id=cid AND business_date>=d)
 THEN RAISE EXCEPTION 'CREDIT_RATE_DATE_REJECTED'; END IF;
 INSERT INTO credit.contract_rate_history VALUES(cid,d,b,s,p,b+s-p,'STAFF_COMPONENTS',why,actor,clock_timestamp());
END $$;
CREATE FUNCTION credit.record_daily_interest(cid uuid,d date,java_amount numeric)
RETURNS SETOF credit.daily_interest LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
DECLARE c credit.loan_contract%ROWTYPE; principal numeric; r numeric; days integer; kind text; expected numeric;
BEGIN
 SELECT * INTO c FROM credit.loan_contract WHERE contract_id=cid FOR UPDATE;
 IF NOT FOUND THEN RAISE EXCEPTION 'CREDIT_CONTRACT_NOT_FOUND'; END IF;
 IF EXISTS(SELECT 1 FROM credit.daily_interest WHERE contract_id=cid AND business_date=d) THEN
  RETURN QUERY SELECT * FROM credit.daily_interest WHERE contract_id=cid AND business_date=d; RETURN;
 END IF;
 IF d IS NULL OR d<c.start_date OR d>=(clock_timestamp() AT TIME ZONE 'Asia/Seoul')::date OR c.status<>'ACTIVE'
 THEN RAISE EXCEPTION 'CREDIT_INTEREST_DATE_REJECTED'; END IF;
 SELECT coalesce(sum(l.debit-l.credit),0) INTO principal FROM credit.journal_line l JOIN credit.journal j USING(journal_id)
 WHERE l.ledger_account_id=c.principal_ledger_account_id AND j.status='POSTED'
 AND j.occurred_at<((d+1)::timestamp AT TIME ZONE 'Asia/Seoul');
 SELECT annual_rate INTO r FROM credit.contract_rate_history WHERE contract_id=cid AND effective_date<=d ORDER BY effective_date DESC LIMIT 1;
 IF r IS NULL THEN RAISE EXCEPTION 'CREDIT_RATE_HISTORY_MISSING'; END IF;
 kind:='NORMAL';
 IF d>c.maturity_date THEN r:=least(r+.03,.15); kind:='OVERDUE_PRINCIPAL'; END IF;
 days:=extract(doy FROM make_date(extract(year FROM d)::int,12,31));
 expected:=credit.interest_half_even(principal,r,days);
 IF java_amount IS DISTINCT FROM expected THEN RAISE EXCEPTION 'CREDIT_INTEREST_CALCULATION_MISMATCH'; END IF;
 INSERT INTO credit.daily_interest VALUES(cid,d,principal,r,kind,days,expected,clock_timestamp());
 RETURN QUERY SELECT * FROM credit.daily_interest WHERE contract_id=cid AND business_date=d;
END $$;
REVOKE ALL ON credit.contract_rate_history,credit.daily_interest FROM PUBLIC,fink_credit_app;
GRANT SELECT ON credit.contract_rate_history,credit.daily_interest TO fink_credit_app;
REVOKE ALL ON FUNCTION credit.seed_contract_rate(),credit.interest_half_even(numeric,numeric,integer),
 credit.schedule_contract_rate(uuid,uuid,date,numeric,numeric,numeric,text),credit.record_daily_interest(uuid,date,numeric) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION credit.schedule_contract_rate(uuid,uuid,date,numeric,numeric,numeric,text),credit.record_daily_interest(uuid,date,numeric) TO fink_credit_app;
