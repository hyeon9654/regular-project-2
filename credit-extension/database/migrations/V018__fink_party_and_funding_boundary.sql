-- Review draft. Development DB application requires separate approval.
DO $$ BEGIN
 IF host(inet_server_addr())<>'127.0.0.1' OR NOT (
  (inet_server_port()=15432 AND current_database()='fink_credit_dev' AND current_user='fink_credit_migrator' AND EXISTS(SELECT 1 FROM credit_guard.environment_marker WHERE singleton AND project_code='credit-extension-dev-v1')) OR
  (current_database() ~ '^fink_credit_phase094_[0-9a-f]{32}$' AND current_user='credit_owner' AND EXISTS(SELECT 1 FROM credit_guard.environment_marker WHERE singleton AND project_code='credit-extension-phase094-test')))
 THEN RAISE EXCEPTION 'CREDIT_DATABASE_IDENTITY_REJECTED'; END IF;
END $$;
CREATE TABLE credit.fink_party(
 identity_id uuid PRIMARY KEY REFERENCES credit.fink_identity(identity_id),
 source text NOT NULL DEFAULT 'FINK' CHECK(source='FINK'),
 created_at timestamptz NOT NULL DEFAULT clock_timestamp()
);
CREATE FUNCTION credit.enroll_fink_party(i uuid) RETURNS uuid LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
BEGIN
 PERFORM identity_id FROM credit.fink_identity WHERE identity_id=i AND issuer='fink-server1' AND kind='CUSTOMER' FOR UPDATE;
 IF NOT FOUND THEN RAISE EXCEPTION 'CREDIT_FORBIDDEN'; END IF;
 INSERT INTO credit.fink_party(identity_id) VALUES(i) ON CONFLICT DO NOTHING;
 RETURN i;
END $$;
CREATE TABLE credit.fink_contract_binding(
 contract_id uuid PRIMARY KEY REFERENCES credit.loan_contract(contract_id),
 identity_id uuid NOT NULL REFERENCES credit.fink_party(identity_id),
 UNIQUE(contract_id,identity_id)
);
CREATE FUNCTION credit.require_fink_contract() RETURNS trigger LANGUAGE plpgsql SET search_path=pg_catalog,credit,pg_temp AS $$
BEGIN
 IF NOT EXISTS(SELECT 1 FROM credit.loan_contract c JOIN credit.test_member m USING(member_id)
   WHERE c.contract_id=NEW.contract_id AND c.member_id=NEW.identity_id AND NOT m.is_test)
 THEN RAISE EXCEPTION 'CREDIT_TEST_CONTRACT_NOT_ALLOWED'; END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER fink_contract_origin BEFORE INSERT OR UPDATE ON credit.fink_contract_binding FOR EACH ROW EXECUTE FUNCTION credit.require_fink_contract();
CREATE TABLE credit.fink_account_binding(
 binding_id uuid PRIMARY KEY DEFAULT gen_random_uuid(),identity_id uuid NOT NULL REFERENCES credit.fink_party(identity_id),
 external_account_id bigint NOT NULL CHECK(external_account_id>0),
 observed_at timestamptz NOT NULL,source text NOT NULL CHECK(source='FINK_LIVE'),
 account_state text NOT NULL CHECK(account_state IN ('ACTIVE','FROZEN','CLOSED','UNKNOWN')),
 UNIQUE(identity_id,external_account_id),UNIQUE(external_account_id)
);
-- No application write grant: only a future attested platform adapter may register live account evidence.
CREATE TABLE credit.fink_funding_intent(
 intent_id uuid PRIMARY KEY DEFAULT gen_random_uuid(),identity_id uuid NOT NULL REFERENCES credit.fink_party(identity_id),
 contract_id uuid NOT NULL,kind text NOT NULL CHECK(kind IN ('DRAW','REPAY')),request_key varchar(128) NOT NULL CHECK(request_key ~ '^[A-Za-z0-9._:-]{1,128}$'),
 amount numeric NOT NULL CHECK(amount>0 AND amount=trunc(amount) AND amount<=999999999999999999),external_account_id bigint NOT NULL CHECK(external_account_id>0),
 upstream_request_id uuid NOT NULL UNIQUE DEFAULT gen_random_uuid(),
 state text NOT NULL DEFAULT 'PREPARED' CHECK(state IN ('PREPARED','REMOTE_UNKNOWN','REMOTE_CONFIRMED','CREDIT_COMMITTED','RECONCILED','REVIEW_REQUIRED')),
 remote_reference varchar(120),created_at timestamptz NOT NULL DEFAULT clock_timestamp(),updated_at timestamptz NOT NULL DEFAULT clock_timestamp(),
 UNIQUE(identity_id,kind,request_key),FOREIGN KEY(contract_id,identity_id) REFERENCES credit.fink_contract_binding(contract_id,identity_id),
 FOREIGN KEY(identity_id,external_account_id) REFERENCES credit.fink_account_binding(identity_id,external_account_id),
 CHECK(state NOT IN ('REMOTE_CONFIRMED','CREDIT_COMMITTED','RECONCILED') OR remote_reference IS NOT NULL)
);
CREATE FUNCTION credit.guard_fink_funding() RETURNS trigger LANGUAGE plpgsql SET search_path=pg_catalog,credit,pg_temp AS $$
BEGIN
 IF TG_OP='INSERT' THEN
  IF NEW.state<>'PREPARED' OR NEW.remote_reference IS NOT NULL THEN RAISE EXCEPTION 'CREDIT_FUNDING_INITIAL_STATE_REJECTED'; END IF;
  RETURN NEW;
 END IF;
 IF TG_OP='DELETE' THEN RAISE EXCEPTION 'CREDIT_FUNDING_IMMUTABLE'; END IF;
 IF ROW(NEW.identity_id,NEW.contract_id,NEW.kind,NEW.request_key,NEW.amount,NEW.external_account_id,NEW.upstream_request_id)
 IS DISTINCT FROM ROW(OLD.identity_id,OLD.contract_id,OLD.kind,OLD.request_key,OLD.amount,OLD.external_account_id,OLD.upstream_request_id)
 OR OLD.state='RECONCILED' OR (OLD.remote_reference IS NOT NULL AND NEW.remote_reference IS DISTINCT FROM OLD.remote_reference)
 OR NOT ((OLD.state='PREPARED' AND NEW.state IN ('REMOTE_UNKNOWN','REMOTE_CONFIRMED','REVIEW_REQUIRED'))
 OR (OLD.state='REMOTE_UNKNOWN' AND NEW.state IN ('REMOTE_CONFIRMED','REVIEW_REQUIRED'))
 OR (OLD.state='REMOTE_CONFIRMED' AND NEW.state IN ('CREDIT_COMMITTED','REVIEW_REQUIRED'))
 OR (OLD.state='CREDIT_COMMITTED' AND NEW.state IN ('RECONCILED','REVIEW_REQUIRED')))
 THEN RAISE EXCEPTION 'CREDIT_FUNDING_TRANSITION_REJECTED'; END IF;
 NEW.updated_at:=clock_timestamp();RETURN NEW;
END $$;
CREATE TRIGGER fink_funding_immutable BEFORE INSERT OR UPDATE OR DELETE ON credit.fink_funding_intent FOR EACH ROW EXECUTE FUNCTION credit.guard_fink_funding();
CREATE INDEX fink_recovery_queue ON credit.fink_funding_intent(state,updated_at) WHERE state<>'RECONCILED';
REVOKE ALL ON credit.fink_party,credit.fink_contract_binding,credit.fink_account_binding,credit.fink_funding_intent FROM PUBLIC,fink_credit_app;
GRANT SELECT ON credit.fink_party,credit.fink_contract_binding,credit.fink_account_binding,credit.fink_funding_intent TO fink_credit_app;
REVOKE ALL ON FUNCTION credit.enroll_fink_party(uuid),credit.require_fink_contract(),credit.guard_fink_funding() FROM PUBLIC;
GRANT EXECUTE ON FUNCTION credit.enroll_fink_party(uuid) TO fink_credit_app;
