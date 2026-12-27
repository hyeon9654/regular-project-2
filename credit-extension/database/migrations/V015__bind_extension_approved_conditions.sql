DO $$ BEGIN
 IF current_database()<>'fink_credit_dev' OR current_user<>'fink_credit_migrator' OR inet_server_port()<>15432 OR host(inet_server_addr())<>'127.0.0.1'
 OR NOT EXISTS(SELECT 1 FROM credit_guard.environment_marker WHERE singleton AND project_code='credit-extension-dev-v1') THEN RAISE EXCEPTION 'CREDIT_DATABASE_IDENTITY_REJECTED';END IF;
END $$;
CREATE OR REPLACE FUNCTION credit.decide_extension(actor uuid,eid uuid,yes boolean,rate numeric,why text) RETURNS SETOF credit.contract_extension LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
DECLARE e credit.contract_extension%ROWTYPE;
BEGIN
 IF NOT EXISTS(SELECT 1 FROM credit.demo_principal WHERE principal_id=actor AND role='STAFF' AND can_approve) THEN RAISE EXCEPTION 'CREDIT_FORBIDDEN';END IF;
 SELECT * INTO e FROM credit.contract_extension WHERE extension_id=eid FOR UPDATE;
 IF e.extension_id IS NULL OR e.status<>'REQUESTED' OR yes IS NULL OR why IS NULL OR length(btrim(why)) NOT BETWEEN 1 AND 1000 OR(yes AND rate IS NULL) THEN RAISE EXCEPTION 'CREDIT_EXTENSION_STATE_CONFLICT';END IF;
 UPDATE credit.contract_extension SET conditions_version=gen_random_uuid(),status=CASE WHEN yes THEN 'APPROVED' ELSE 'REJECTED' END,annual_rate=CASE WHEN yes THEN rate END,staff_id=actor,reason=why WHERE extension_id=eid RETURNING * INTO e;RETURN NEXT e;
END $$;
CREATE OR REPLACE FUNCTION credit.request_extension(actor uuid,cid uuid) RETURNS SETOF credit.contract_extension LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
DECLARE c credit.loan_contract%ROWTYPE;m date;e credit.contract_extension%ROWTYPE;
BEGIN
 SELECT * INTO c FROM credit.loan_contract WHERE contract_id=cid FOR UPDATE;m:=credit.effective_maturity(cid);
 IF c.member_id IS DISTINCT FROM actor THEN RAISE EXCEPTION 'CREDIT_FORBIDDEN';END IF;
 IF c.status<>'ACTIVE' OR m<=(clock_timestamp() AT TIME ZONE 'Asia/Seoul')::date OR EXISTS(SELECT 1 FROM credit.contract_closure WHERE contract_id=cid) THEN RAISE EXCEPTION 'CREDIT_EXTENSION_NOT_ELIGIBLE';END IF;
 PERFORM credit.require_finance_ready(cid);PERFORM credit.require_workflow_eligibility(actor);
 IF EXISTS(SELECT 1 FROM credit.invoice_balance WHERE contract_id=cid AND collection_authorized AND effective_due<(clock_timestamp() AT TIME ZONE 'Asia/Seoul')::date AND normal_unpaid+overdue_unpaid>0) THEN RAISE EXCEPTION 'CREDIT_DELINQUENT';END IF;
 IF EXISTS(SELECT 1 FROM credit.contract_extension WHERE contract_id=cid AND status IN('REQUESTED','APPROVED','AGREED')) THEN RAISE EXCEPTION 'CREDIT_EXTENSION_STATE_CONFLICT';END IF;
 INSERT INTO credit.contract_extension(contract_id,member_id,status,old_maturity,new_maturity) VALUES(cid,actor,'REQUESTED',m,(m+interval '1 year')::date) RETURNING * INTO e;RETURN NEXT e;
END $$;
