DO $$ BEGIN
 IF current_database()<>'fink_credit_dev' OR current_user<>'fink_credit_migrator'
 OR inet_server_port()<>15432 OR host(inet_server_addr())<>'127.0.0.1'
 OR NOT EXISTS(SELECT 1 FROM credit_guard.environment_marker WHERE singleton AND project_code='credit-extension-dev-v1')
 THEN RAISE EXCEPTION 'CREDIT_DATABASE_IDENTITY_REJECTED'; END IF;
END $$;
CREATE TABLE credit.application_review(
 review_id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
 application_id uuid NOT NULL UNIQUE REFERENCES credit.loan_application(application_id),
 staff_id uuid NOT NULL REFERENCES credit.demo_principal(principal_id),
 decision text NOT NULL CHECK(decision IN('APPROVED','REJECTED')),
 reason text NOT NULL CHECK(length(btrim(reason)) BETWEEN 1 AND 1000),
 approved_limit numeric, approved_rate numeric,
 decided_at timestamptz NOT NULL DEFAULT clock_timestamp()
);
CREATE FUNCTION credit.immutable_workflow_history() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN RAISE EXCEPTION 'CREDIT_WORKFLOW_HISTORY_IMMUTABLE'; END $$;
CREATE TRIGGER tr_review_immutable BEFORE UPDATE OR DELETE ON credit.application_review
 FOR EACH ROW EXECUTE FUNCTION credit.immutable_workflow_history();
CREATE FUNCTION credit.review_application(actor uuid,aid uuid,approve boolean,lim numeric,rate numeric,why text)
RETURNS SETOF credit.loan_application LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
DECLARE a credit.loan_application%ROWTYPE;
BEGIN
 IF NOT EXISTS(SELECT 1 FROM credit.demo_principal WHERE principal_id=actor AND role='STAFF' AND can_approve) THEN RAISE EXCEPTION 'CREDIT_FORBIDDEN'; END IF;
 SELECT * INTO a FROM credit.loan_application WHERE application_id=aid FOR UPDATE;
 IF NOT FOUND THEN RAISE EXCEPTION 'CREDIT_APPLICATION_NOT_FOUND'; END IF;
 IF a.status<>'SUBMITTED' THEN RAISE EXCEPTION 'CREDIT_APPLICATION_STATE_CONFLICT'; END IF;
 IF approve IS NULL OR why IS NULL OR length(btrim(why)) NOT BETWEEN 1 AND 1000 THEN RAISE EXCEPTION 'CREDIT_INVALID_INPUT'; END IF;
 IF approve AND (lim IS NULL OR rate IS NULL OR lim NOT BETWEEN 500000 AND a.requested_limit OR mod(lim,100000)<>0
     OR rate NOT BETWEEN 0 AND 0.12 OR rate<>trunc(rate,12)) THEN RAISE EXCEPTION 'CREDIT_INVALID_INPUT'; END IF;
 UPDATE credit.loan_application SET status=CASE WHEN approve THEN 'APPROVED' ELSE 'REJECTED' END,
  approved_limit=CASE WHEN approve THEN lim END,approved_rate=CASE WHEN approve THEN rate END,
  conditions_version=CASE WHEN approve THEN gen_random_uuid() END,updated_at=clock_timestamp()
 WHERE application_id=aid RETURNING * INTO a;
 INSERT INTO credit.application_review(application_id,staff_id,decision,reason,approved_limit,approved_rate)
 VALUES(aid,actor,a.status,btrim(why),a.approved_limit,a.approved_rate);
 RETURN NEXT a;
END $$;
REVOKE ALL ON credit.application_review FROM PUBLIC,fink_credit_app;
GRANT SELECT ON credit.application_review TO fink_credit_app;
REVOKE ALL ON FUNCTION credit.immutable_workflow_history(),credit.review_application(uuid,uuid,boolean,numeric,numeric,text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION credit.review_application(uuid,uuid,boolean,numeric,numeric,text) TO fink_credit_app;
