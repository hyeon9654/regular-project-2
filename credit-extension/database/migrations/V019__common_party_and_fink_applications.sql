-- Development application is NOT approved. Test only in the isolated full-schema harness.
DO $$ BEGIN
 IF current_database()<>'fink_credit_dev' OR current_user<>'fink_credit_migrator'
 OR inet_server_port()<>15432 OR host(inet_server_addr())<>'127.0.0.1'
 OR NOT EXISTS(SELECT 1 FROM credit_guard.environment_marker WHERE singleton AND project_code='credit-extension-dev-v1')
 THEN RAISE EXCEPTION 'CREDIT_DATABASE_IDENTITY_REJECTED'; END IF;
END $$;

CREATE TABLE credit.party(
 party_id uuid PRIMARY KEY,source text NOT NULL CHECK(source IN('TEST','FINK')),
 kind text NOT NULL CHECK(kind IN('TEST','CUSTOMER','STAFF')),
 identity_id uuid UNIQUE REFERENCES credit.fink_identity(identity_id),created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
 CHECK((source='TEST' AND kind='TEST' AND identity_id IS NULL) OR(source='FINK' AND kind IN('CUSTOMER','STAFF') AND identity_id=party_id AND identity_id IS NOT NULL))
);
INSERT INTO credit.party(party_id,source,kind) SELECT member_id,'TEST','TEST' FROM credit.test_member;
CREATE FUNCTION credit.guard_test_party_identity() RETURNS trigger LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
BEGIN
 IF TG_OP='UPDATE' AND NEW.member_id IS DISTINCT FROM OLD.member_id THEN RAISE EXCEPTION 'CREDIT_PARTY_IDENTITY_IMMUTABLE'; END IF;
 IF EXISTS(SELECT 1 FROM credit.party WHERE party_id=NEW.member_id AND source<>'TEST') THEN RAISE EXCEPTION 'CREDIT_TEST_PARTY_REQUIRED'; END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER tr_test_party_identity BEFORE INSERT OR UPDATE ON credit.test_member FOR EACH ROW EXECUTE FUNCTION credit.guard_test_party_identity();
CREATE FUNCTION credit.seed_test_party() RETURNS trigger LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
BEGIN INSERT INTO credit.party(party_id,source,kind) VALUES(NEW.member_id,'TEST','TEST'); RETURN NEW; END $$;
CREATE TRIGGER tr_test_party AFTER INSERT ON credit.test_member FOR EACH ROW EXECUTE FUNCTION credit.seed_test_party();
CREATE TRIGGER tr_party_immutable BEFORE UPDATE OR DELETE ON credit.party FOR EACH ROW EXECUTE FUNCTION credit.immutable_workflow_history();
ALTER TABLE credit.loan_contract DROP CONSTRAINT loan_contract_member_id_fkey;
ALTER TABLE credit.loan_contract ADD FOREIGN KEY(member_id) REFERENCES credit.party(party_id);
ALTER TABLE credit.loan_application DROP CONSTRAINT loan_application_member_id_fkey;
ALTER TABLE credit.loan_application ADD FOREIGN KEY(member_id) REFERENCES credit.party(party_id);
ALTER TABLE credit.application_review DROP CONSTRAINT application_review_staff_id_fkey;
ALTER TABLE credit.application_review ADD FOREIGN KEY(staff_id) REFERENCES credit.party(party_id);

CREATE FUNCTION credit.enroll_fink_actor(i uuid) RETURNS uuid LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
DECLARE k text;
BEGIN
 SELECT kind INTO k FROM credit.fink_identity WHERE identity_id=i AND issuer='fink-server1' FOR UPDATE;
 IF NOT FOUND THEN RAISE EXCEPTION 'CREDIT_FORBIDDEN'; END IF;
 INSERT INTO credit.party(party_id,source,kind,identity_id) VALUES(i,'FINK',k,i) ON CONFLICT(party_id) DO NOTHING;
 IF NOT EXISTS(SELECT 1 FROM credit.party WHERE party_id=i AND source='FINK' AND kind=k AND identity_id=i) THEN RAISE EXCEPTION 'CREDIT_FORBIDDEN'; END IF;
 RETURN i;
END $$;
CREATE OR REPLACE FUNCTION credit.enroll_fink_party(i uuid) RETURNS uuid LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
BEGIN
 PERFORM credit.enroll_fink_actor(i);
 IF NOT EXISTS(SELECT 1 FROM credit.party WHERE party_id=i AND source='FINK' AND kind='CUSTOMER') THEN RAISE EXCEPTION 'CREDIT_FORBIDDEN'; END IF;
 INSERT INTO credit.fink_party(identity_id) VALUES(i) ON CONFLICT DO NOTHING;
 RETURN i;
END $$;
-- Backfill any identity-only enrollments, without copying test_member or customer_account rows.
SELECT credit.enroll_fink_actor(identity_id) FROM credit.fink_party;
ALTER TABLE credit.fink_party ADD FOREIGN KEY(identity_id) REFERENCES credit.party(party_id);
ALTER TABLE credit.fink_contract_binding ADD COLUMN dates_provisional boolean NOT NULL DEFAULT true CHECK(dates_provisional);

CREATE TABLE credit.fink_application_binding(
 application_id uuid PRIMARY KEY REFERENCES credit.loan_application(application_id),
 identity_id uuid NOT NULL REFERENCES credit.fink_party(identity_id),external_account_id bigint NOT NULL,
 pending_contract_id uuid UNIQUE REFERENCES credit.loan_contract(contract_id) DEFERRABLE INITIALLY DEFERRED,
 FOREIGN KEY(identity_id,external_account_id) REFERENCES credit.fink_account_binding(identity_id,external_account_id)
);
CREATE FUNCTION credit.accept_fink_snapshot(actor uuid,account bigint,s jsonb) RETURNS timestamptz
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
DECLARE observed timestamptz; selected jsonb; n integer;t timestamptz:=clock_timestamp();
BEGIN
 IF s IS NULL OR s->>'source' IS DISTINCT FROM 'FINK_LIVE' OR s->>'memberVerified' IS DISTINCT FROM 'true'
 OR NOT EXISTS(SELECT 1 FROM credit.fink_identity WHERE identity_id=actor AND kind='CUSTOMER' AND subject=(s->>'memberSubject')::bigint)
 THEN RAISE EXCEPTION 'CREDIT_PLATFORM_STATE_UNKNOWN'; END IF;
 observed:=(s->>'observedAt')::timestamptz;
 IF observed IS NULL OR observed>t OR t-observed>=interval '60 seconds' THEN RAISE EXCEPTION 'CREDIT_ELIGIBILITY_EXPIRED'; END IF;
 IF s->>'fds' IS DISTINCT FROM 'CLEAR' OR s->>'explanation' IS DISTINCT FROM 'CLEAR' THEN RAISE EXCEPTION 'CREDIT_PLATFORM_RESTRICTED'; END IF;
 SELECT count(*),jsonb_agg(a)->0 INTO n,selected FROM jsonb_array_elements(s->'accounts') a WHERE (a->>'accountId')::bigint=account;
 IF account IS NULL OR account<=0 OR n<>1 THEN RAISE EXCEPTION 'CREDIT_FORBIDDEN'; END IF;
 IF selected->>'accountState' IS DISTINCT FROM 'ACTIVE' OR selected->>'frozen' IS DISTINCT FROM 'CLEAR' THEN RAISE EXCEPTION 'CREDIT_PLATFORM_STATE_UNKNOWN'; END IF;
 INSERT INTO credit.fink_account_binding(identity_id,external_account_id,observed_at,source,account_state)
 VALUES(actor,account,observed,'FINK_LIVE','ACTIVE')
 ON CONFLICT(identity_id,external_account_id) DO UPDATE SET observed_at=EXCLUDED.observed_at,account_state=EXCLUDED.account_state;
 RETURN observed;
END $$;
CREATE FUNCTION credit.submit_fink_application(actor uuid,account bigint,requested numeric,payday integer,cap numeric,rate numeric,s jsonb,expires timestamptz)
RETURNS SETOF credit.loan_application LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
DECLARE a credit.loan_application%ROWTYPE;observed timestamptz;
BEGIN
 PERFORM credit.enroll_fink_party(actor);PERFORM party_id FROM credit.party WHERE party_id=actor FOR UPDATE;
 IF expires IS NULL OR expires<=clock_timestamp() OR expires>clock_timestamp()+interval '30 seconds' THEN RAISE EXCEPTION 'CREDIT_FORBIDDEN';END IF;
 IF EXISTS(SELECT 1 FROM credit.loan_contract WHERE member_id=actor AND status<>'CLOSED') THEN RAISE EXCEPTION 'CREDIT_ACTIVE_CONTRACT_EXISTS'; END IF;
 IF EXISTS(SELECT 1 FROM credit.loan_application WHERE member_id=actor AND status IN('SUBMITTED','APPROVED','AGREED')) THEN RAISE EXCEPTION 'CREDIT_OPEN_APPLICATION_EXISTS'; END IF;
 IF cap IS NULL OR rate IS NULL OR cap NOT BETWEEN 500000 AND 30000000 OR mod(cap,100000)<>0 OR rate NOT BETWEEN 0 AND .12 OR rate<>trunc(rate,12)
 OR requested IS NULL OR requested NOT BETWEEN 500000 AND 30000000 OR mod(requested,100000)<>0 OR payday IS NULL OR payday NOT BETWEEN 1 AND 28 THEN RAISE EXCEPTION 'CREDIT_INVALID_INPUT'; END IF;
 observed:=credit.accept_fink_snapshot(actor,account,s);
 INSERT INTO credit.loan_application(member_id,requested_limit,payment_day,status,recommended_limit,recommended_rate,recommendation_reason,eligibility_observed_at)
 VALUES(actor,requested,payday,'SUBMITTED',least(requested,cap),rate,'EDUCATIONAL_CONFIG_ONLY; no verified income, DSR or credit score',observed) RETURNING * INTO a;
 INSERT INTO credit.fink_application_binding(application_id,identity_id,external_account_id) VALUES(a.application_id,actor,account);
 RETURN NEXT a;
END $$;
CREATE OR REPLACE FUNCTION credit.require_fink_contract() RETURNS trigger LANGUAGE plpgsql SET search_path=pg_catalog,credit,pg_temp AS $$
BEGIN
 IF NOT EXISTS(SELECT 1 FROM credit.loan_contract c JOIN credit.party p ON p.party_id=c.member_id
   JOIN credit.fink_application_binding b ON b.pending_contract_id=c.contract_id AND b.identity_id=p.party_id
   WHERE c.contract_id=NEW.contract_id AND c.member_id=NEW.identity_id AND p.source='FINK' AND p.kind='CUSTOMER')
 THEN RAISE EXCEPTION 'CREDIT_TEST_CONTRACT_NOT_ALLOWED'; END IF;RETURN NEW;
END $$;
CREATE FUNCTION credit.guard_live_contract() RETURNS trigger LANGUAGE plpgsql SET search_path=pg_catalog,credit,pg_temp AS $$
BEGIN
 IF EXISTS(SELECT 1 FROM credit.party WHERE party_id=NEW.member_id AND source='FINK') THEN
  IF TG_OP<>'INSERT' THEN RAISE EXCEPTION 'CREDIT_LIVE_DEPENDENCY_UNAVAILABLE'; END IF;
  IF current_user<>'fink_credit_migrator' OR NEW.status<>'AGREEMENT_PENDING' OR NEW.used_principal<>0
   OR NOT EXISTS(SELECT 1 FROM credit.loan_application a JOIN credit.fink_application_binding b USING(application_id)
     WHERE b.pending_contract_id=NEW.contract_id AND a.member_id=NEW.member_id AND b.identity_id=a.member_id AND a.status='APPROVED'
     AND a.approved_limit=NEW.agreed_limit AND a.approved_rate=NEW.annual_rate AND a.payment_day=NEW.payment_day)
  THEN RAISE EXCEPTION 'CREDIT_LIVE_DEPENDENCY_UNAVAILABLE'; END IF;
 END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER zz_live_contract_guard BEFORE INSERT OR UPDATE ON credit.loan_contract FOR EACH ROW EXECUTE FUNCTION credit.guard_live_contract();
CREATE FUNCTION credit.review_fink_application(staff uuid,aid uuid,yes boolean,lim numeric,rate numeric,why text,authorized boolean,expires timestamptz,s jsonb)
RETURNS SETOF credit.loan_application LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
DECLARE a credit.loan_application%ROWTYPE;b credit.fink_application_binding%ROWTYPE;cid uuid:=gen_random_uuid();principal uuid:=gen_random_uuid();t timestamptz;d date;
BEGIN
 -- Capability/expiry come ONLY from the verified mTLS principal, never browser JSON. DB app is a trusted service boundary.
 PERFORM credit.enroll_fink_actor(staff);
 IF authorized IS DISTINCT FROM true OR expires IS NULL OR expires<=clock_timestamp() OR expires>clock_timestamp()+interval '30 seconds'
 OR NOT EXISTS(SELECT 1 FROM credit.party WHERE party_id=staff AND source='FINK' AND kind='STAFF') THEN RAISE EXCEPTION 'CREDIT_FORBIDDEN'; END IF;
 SELECT * INTO b FROM credit.fink_application_binding WHERE application_id=aid;
 IF NOT FOUND THEN RAISE EXCEPTION 'CREDIT_APPLICATION_NOT_FOUND'; END IF;
 PERFORM party_id FROM credit.party WHERE party_id=b.identity_id FOR UPDATE;
 SELECT * INTO a FROM credit.loan_application WHERE application_id=aid FOR UPDATE;
 IF a.status<>'SUBMITTED' THEN RAISE EXCEPTION 'CREDIT_APPLICATION_STATE_CONFLICT'; END IF;
 IF yes IS NULL OR why IS NULL OR length(btrim(why)) NOT BETWEEN 1 AND 1000 THEN RAISE EXCEPTION 'CREDIT_INVALID_INPUT'; END IF;
 IF yes THEN
  IF lim IS NULL OR rate IS NULL OR lim NOT BETWEEN 500000 AND a.requested_limit OR mod(lim,100000)<>0 OR rate NOT BETWEEN 0 AND .12 OR rate<>trunc(rate,12) THEN RAISE EXCEPTION 'CREDIT_INVALID_INPUT'; END IF;
  PERFORM credit.accept_fink_snapshot(a.member_id,b.external_account_id,s);
  IF EXISTS(SELECT 1 FROM credit.loan_contract WHERE member_id=a.member_id AND status<>'CLOSED') THEN RAISE EXCEPTION 'CREDIT_ACTIVE_CONTRACT_EXISTS'; END IF;
 END IF;
 -- Recheck the current clock after locks, even for refusal: expired authority must not finalize a decision.
 t:=clock_timestamp();IF expires<=t THEN RAISE EXCEPTION 'CREDIT_FORBIDDEN';END IF;d:=(t AT TIME ZONE 'Asia/Seoul')::date;
 UPDATE credit.loan_application SET status=CASE WHEN yes THEN 'APPROVED' ELSE 'REJECTED' END,
  approved_limit=CASE WHEN yes THEN lim END,approved_rate=CASE WHEN yes THEN rate END,
  conditions_version=CASE WHEN yes THEN gen_random_uuid() END,updated_at=t WHERE application_id=aid RETURNING * INTO a;
 INSERT INTO credit.application_review(application_id,staff_id,decision,reason,approved_limit,approved_rate) VALUES(aid,staff,a.status,btrim(why),a.approved_limit,a.approved_rate);
 IF yes THEN
  UPDATE credit.fink_application_binding SET pending_contract_id=cid WHERE application_id=aid;
  INSERT INTO credit.ledger_account(ledger_account_id,code,account_class,normal_side) VALUES(principal,'FINK-PRINCIPAL-'||cid::text,'ASSET','DEBIT');
  -- Provisional dates only. Activation is blocked; final dates MUST be based on genuine activation in a later approved engine.
  INSERT INTO credit.loan_contract(contract_id,member_id,principal_ledger_account_id,agreed_limit,status,start_date,maturity_date,annual_rate,payment_day,created_at,updated_at)
  VALUES(cid,a.member_id,principal,lim,'AGREEMENT_PENDING',d,(d+interval '1 year')::date,rate,a.payment_day,t,t);
  INSERT INTO credit.fink_contract_binding(contract_id,identity_id) VALUES(cid,a.member_id);
 END IF;
 RETURN NEXT a;
END $$;
CREATE VIEW credit.fink_application_overview AS
 SELECT a.*,b.external_account_id,b.pending_contract_id,i.subject AS platform_subject
 FROM credit.loan_application a JOIN credit.fink_application_binding b USING(application_id)
 JOIN credit.fink_identity i ON i.identity_id=b.identity_id;
REVOKE ALL ON credit.party,credit.fink_application_binding FROM PUBLIC,fink_credit_app;
REVOKE ALL ON credit.fink_application_overview FROM PUBLIC;
GRANT SELECT ON credit.party,credit.fink_application_binding,credit.fink_application_overview TO fink_credit_app;
REVOKE ALL ON FUNCTION credit.guard_test_party_identity(),credit.seed_test_party(),credit.enroll_fink_actor(uuid),credit.accept_fink_snapshot(uuid,bigint,jsonb),credit.guard_live_contract(),
 credit.submit_fink_application(uuid,bigint,numeric,integer,numeric,numeric,jsonb,timestamptz),credit.review_fink_application(uuid,uuid,boolean,numeric,numeric,text,boolean,timestamptz,jsonb) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION credit.submit_fink_application(uuid,bigint,numeric,integer,numeric,numeric,jsonb,timestamptz),credit.review_fink_application(uuid,uuid,boolean,numeric,numeric,text,boolean,timestamptz,jsonb) TO fink_credit_app;
