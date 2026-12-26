DO $$ BEGIN
 IF current_database()<>'fink_credit_dev' OR current_user<>'fink_credit_migrator'
 OR inet_server_port()<>15432 OR host(inet_server_addr())<>'127.0.0.1'
 OR NOT EXISTS(SELECT 1 FROM credit_guard.environment_marker WHERE singleton AND project_code='credit-extension-dev-v1')
 THEN RAISE EXCEPTION 'CREDIT_DATABASE_IDENTITY_REJECTED'; END IF;
END $$;
CREATE TABLE credit.demo_principal(
 principal_id uuid PRIMARY KEY REFERENCES credit.test_member(member_id),
 role text NOT NULL CHECK(role IN ('CUSTOMER','STAFF')),
 can_approve boolean NOT NULL DEFAULT false CHECK(NOT can_approve OR role='STAFF')
);
CREATE TABLE credit.loan_application(
 application_id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
 member_id uuid NOT NULL REFERENCES credit.test_member(member_id),
 requested_limit numeric NOT NULL CHECK(requested_limit BETWEEN 500000 AND 30000000 AND mod(requested_limit,100000)=0),
 payment_day integer NOT NULL CHECK(payment_day BETWEEN 1 AND 28),
 status text NOT NULL CHECK(status IN ('SUBMITTED','APPROVED','REJECTED','AGREED','ACTIVATED')),
 recommended_limit numeric NOT NULL CHECK(recommended_limit BETWEEN 500000 AND 30000000 AND mod(recommended_limit,100000)=0),
 recommended_rate numeric NOT NULL CHECK(recommended_rate BETWEEN 0 AND 0.12),
 recommendation_reason text NOT NULL,
 eligibility_observed_at timestamptz NOT NULL,
 approved_limit numeric CHECK(approved_limit BETWEEN 500000 AND 30000000 AND mod(approved_limit,100000)=0),
 approved_rate numeric CHECK(approved_rate BETWEEN 0 AND 0.12 AND approved_rate=trunc(approved_rate,12)),
 conditions_version uuid,
 contract_id uuid UNIQUE REFERENCES credit.loan_contract(contract_id),
 created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
 updated_at timestamptz NOT NULL DEFAULT clock_timestamp(),
 CHECK(status NOT IN ('APPROVED','AGREED','ACTIVATED') OR
    (approved_limit IS NOT NULL AND approved_limit<=requested_limit AND approved_rate IS NOT NULL AND conditions_version IS NOT NULL)),
 CHECK((status='ACTIVATED')=(contract_id IS NOT NULL))
);
CREATE UNIQUE INDEX uq_open_credit_application ON credit.loan_application(member_id) WHERE status IN ('SUBMITTED','APPROVED','AGREED');
CREATE INDEX ix_application_member ON credit.loan_application(member_id,created_at);

CREATE FUNCTION credit.require_workflow_eligibility(actor uuid) RETURNS timestamptz LANGUAGE plpgsql AS $$
DECLARE e credit.drawdown_eligibility%ROWTYPE; t timestamptz;
BEGIN
 SELECT * INTO e FROM credit.drawdown_eligibility WHERE member_id=actor FOR SHARE;
 t:=clock_timestamp();
 IF e.member_id IS NULL OR NOT e.confirmed OR e.observed_at>t OR 'UNKNOWN' IN(e.fds,e.frozen,e.explanation,e.delinquency)
 THEN RAISE EXCEPTION 'CREDIT_ELIGIBILITY_UNKNOWN'; END IF;
 IF 'RESTRICTED' IN(e.fds,e.frozen,e.explanation,e.delinquency) THEN RAISE EXCEPTION 'CREDIT_ELIGIBILITY_RESTRICTED'; END IF;
 IF t-e.observed_at>=interval '60 seconds' THEN RAISE EXCEPTION 'CREDIT_ELIGIBILITY_EXPIRED'; END IF;
 RETURN e.observed_at;
END $$;
CREATE FUNCTION credit.submit_application(actor uuid,requested numeric,payday integer,education_cap numeric,education_rate numeric)
RETURNS SETOF credit.loan_application LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
DECLARE observed timestamptz; a credit.loan_application%ROWTYPE;
BEGIN
 IF NOT EXISTS(SELECT 1 FROM credit.demo_principal WHERE principal_id=actor AND role='CUSTOMER') THEN RAISE EXCEPTION 'CREDIT_FORBIDDEN'; END IF;
 PERFORM member_id FROM credit.test_member WHERE member_id=actor FOR UPDATE;
 IF EXISTS(SELECT 1 FROM credit.loan_contract WHERE member_id=actor AND status='ACTIVE') THEN RAISE EXCEPTION 'CREDIT_ACTIVE_CONTRACT_EXISTS'; END IF;
 IF EXISTS(SELECT 1 FROM credit.loan_application WHERE member_id=actor AND status IN ('SUBMITTED','APPROVED','AGREED')) THEN RAISE EXCEPTION 'CREDIT_OPEN_APPLICATION_EXISTS'; END IF;
 observed:=credit.require_workflow_eligibility(actor);
 IF education_cap NOT BETWEEN 500000 AND 30000000 OR mod(education_cap,100000)<>0 OR education_rate NOT BETWEEN 0 AND 0.12
 THEN RAISE EXCEPTION 'CREDIT_INVALID_DEMO_CONFIG'; END IF;
 INSERT INTO credit.loan_application(member_id,requested_limit,payment_day,status,recommended_limit,recommended_rate,recommendation_reason,eligibility_observed_at)
 VALUES(actor,requested,payday,'SUBMITTED',least(requested,education_cap),education_rate,
 'EDUCATIONAL_CONFIG_ONLY: min(requested, configured cap); configured rate; no income/DSR/credit assessment',observed) RETURNING * INTO a;
 RETURN NEXT a;
END $$;
REVOKE ALL ON credit.demo_principal,credit.loan_application FROM PUBLIC,fink_credit_app;
GRANT SELECT ON credit.demo_principal,credit.loan_application TO fink_credit_app;
REVOKE ALL ON FUNCTION credit.require_workflow_eligibility(uuid) FROM PUBLIC;
REVOKE ALL ON FUNCTION credit.submit_application(uuid,numeric,integer,numeric,numeric) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION credit.submit_application(uuid,numeric,integer,numeric,numeric) TO fink_credit_app;
