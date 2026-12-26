DO $$ BEGIN
 IF current_database()<>'fink_credit_dev' OR current_user<>'fink_credit_migrator'
 OR inet_server_port()<>15432 OR host(inet_server_addr())<>'127.0.0.1'
 OR NOT EXISTS(SELECT 1 FROM credit_guard.environment_marker WHERE singleton AND project_code='credit-extension-dev-v1')
 THEN RAISE EXCEPTION 'CREDIT_DATABASE_IDENTITY_REJECTED'; END IF;
END $$;
CREATE TABLE credit.agreement_terms(
 terms_version text PRIMARY KEY, body text NOT NULL, active boolean NOT NULL
);
INSERT INTO credit.agreement_terms VALUES('EDU-2026-01',
 'Educational Fink credit demo only. Approved limit/rate/payment day are bound to conditions_version. One year from activation; no real funds, SMS, income verification or banking signature.',true);
CREATE TABLE credit.application_consent(
 application_id uuid PRIMARY KEY REFERENCES credit.loan_application(application_id),
 member_id uuid NOT NULL REFERENCES credit.test_member(member_id),
 conditions_version uuid NOT NULL,
 terms_version text NOT NULL REFERENCES credit.agreement_terms(terms_version),
 approved_limit numeric NOT NULL, approved_rate numeric NOT NULL, payment_day integer NOT NULL,
 consented_at timestamptz NOT NULL DEFAULT clock_timestamp()
);
CREATE TRIGGER tr_consent_immutable BEFORE UPDATE OR DELETE ON credit.application_consent
 FOR EACH ROW EXECUTE FUNCTION credit.immutable_workflow_history();
CREATE TABLE credit.agreement_otp(
 challenge_id uuid PRIMARY KEY,
 application_id uuid NOT NULL REFERENCES credit.application_consent(application_id),
 member_id uuid NOT NULL REFERENCES credit.test_member(member_id),
 purpose text NOT NULL DEFAULT 'CREDIT_AGREEMENT' CHECK(purpose='CREDIT_AGREEMENT'),
 conditions_version uuid NOT NULL,
 terms_version text NOT NULL REFERENCES credit.agreement_terms(terms_version),
 verifier text NOT NULL CHECK(verifier ~ '^[0-9a-f]{64}$'),
 issued_at timestamptz NOT NULL DEFAULT clock_timestamp(),
 expires_at timestamptz NOT NULL DEFAULT clock_timestamp()+interval '5 minutes',
 failures integer NOT NULL DEFAULT 0 CHECK(failures BETWEEN 0 AND 5),
 verified_at timestamptz, consumed_at timestamptz,
 CHECK(expires_at>issued_at), CHECK(consumed_at IS NULL OR verified_at IS NOT NULL)
);
CREATE INDEX ix_agreement_otp_latest ON credit.agreement_otp(application_id,issued_at DESC);
CREATE FUNCTION credit.lock_customer_application(actor uuid,aid uuid)
RETURNS credit.loan_application LANGUAGE plpgsql AS $$
DECLARE a credit.loan_application%ROWTYPE;
BEGIN
 IF NOT EXISTS(SELECT 1 FROM credit.demo_principal WHERE principal_id=actor AND role='CUSTOMER') THEN RAISE EXCEPTION 'CREDIT_FORBIDDEN'; END IF;
 SELECT * INTO a FROM credit.loan_application WHERE application_id=aid FOR UPDATE;
 IF NOT FOUND THEN RAISE EXCEPTION 'CREDIT_APPLICATION_NOT_FOUND'; END IF;
 IF a.member_id<>actor THEN RAISE EXCEPTION 'CREDIT_FORBIDDEN'; END IF;
 RETURN a;
END $$;
CREATE FUNCTION credit.accept_terms(actor uuid,aid uuid,cv uuid,tv text)
RETURNS SETOF credit.application_consent LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
DECLARE a credit.loan_application%ROWTYPE;
BEGIN
 a:=credit.lock_customer_application(actor,aid);
 IF a.status NOT IN('APPROVED','AGREED') THEN RAISE EXCEPTION 'CREDIT_APPLICATION_STATE_CONFLICT'; END IF;
 IF cv IS DISTINCT FROM a.conditions_version OR NOT EXISTS(SELECT 1 FROM credit.agreement_terms WHERE terms_version=tv AND active)
 THEN RAISE EXCEPTION 'CREDIT_TERMS_CHANGED'; END IF;
 IF EXISTS(SELECT 1 FROM credit.application_consent WHERE application_id=aid AND (conditions_version<>cv OR terms_version<>tv)) THEN RAISE EXCEPTION 'CREDIT_TERMS_CHANGED'; END IF;
 INSERT INTO credit.application_consent(application_id,member_id,conditions_version,terms_version,approved_limit,approved_rate,payment_day)
 VALUES(aid,actor,cv,tv,a.approved_limit,a.approved_rate,a.payment_day) ON CONFLICT DO NOTHING;
 UPDATE credit.loan_application SET status='AGREED',updated_at=clock_timestamp() WHERE application_id=aid;
 RETURN QUERY SELECT * FROM credit.application_consent WHERE application_id=aid;
END $$;
CREATE FUNCTION credit.issue_agreement_otp(actor uuid,aid uuid,cid uuid,hash text)
RETURNS TABLE(challenge_id uuid,expires_at timestamptz) LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
DECLARE a credit.loan_application%ROWTYPE; consent credit.application_consent%ROWTYPE; t timestamptz;
BEGIN
 a:=credit.lock_customer_application(actor,aid); t:=clock_timestamp();
 IF a.status<>'AGREED' THEN RAISE EXCEPTION 'CREDIT_APPLICATION_STATE_CONFLICT'; END IF;
 SELECT * INTO consent FROM credit.application_consent WHERE application_id=aid;
 IF consent.conditions_version<>a.conditions_version THEN RAISE EXCEPTION 'CREDIT_TERMS_CHANGED'; END IF;
 IF EXISTS(SELECT 1 FROM credit.agreement_otp o WHERE o.application_id=aid AND t-o.issued_at<interval '30 seconds')
 THEN RAISE EXCEPTION 'CREDIT_OTP_RESEND_LIMIT'; END IF;
 INSERT INTO credit.agreement_otp(challenge_id,application_id,member_id,conditions_version,terms_version,verifier,issued_at,expires_at)
 VALUES(cid,aid,actor,a.conditions_version,consent.terms_version,hash,t,t+interval '5 minutes');
 RETURN QUERY SELECT o.challenge_id,o.expires_at FROM credit.agreement_otp o WHERE o.challenge_id=cid;
END $$;
-- Wrong codes RETURN a status, so failure counters are committed before Java returns an error.
CREATE FUNCTION credit.same_otp_verifier(a text,b text) RETURNS boolean LANGUAGE plpgsql IMMUTABLE AS $$
DECLARE diff integer:=0; i integer;
BEGIN
 IF a IS NULL OR b IS NULL OR length(a)<>64 OR length(b)<>64 THEN RETURN false; END IF;
 FOR i IN 1..64 LOOP diff:=diff | (ascii(substr(a,i,1)) # ascii(substr(b,i,1))); END LOOP;
 RETURN diff=0;
END $$;
CREATE FUNCTION credit.verify_agreement_otp(actor uuid,aid uuid,cid uuid,candidate text)
RETURNS text LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
DECLARE a credit.loan_application%ROWTYPE; o credit.agreement_otp%ROWTYPE; t timestamptz;
BEGIN
 a:=credit.lock_customer_application(actor,aid); t:=clock_timestamp();
 IF a.status<>'AGREED' THEN RAISE EXCEPTION 'CREDIT_APPLICATION_STATE_CONFLICT'; END IF;
 SELECT * INTO o FROM credit.agreement_otp WHERE challenge_id=cid AND application_id=aid FOR UPDATE;
 IF NOT FOUND OR o.member_id<>actor OR o.conditions_version<>a.conditions_version OR o.consumed_at IS NOT NULL
 OR cid IS DISTINCT FROM(SELECT challenge_id FROM credit.agreement_otp WHERE application_id=aid ORDER BY issued_at DESC LIMIT 1) THEN RETURN 'OTP_REQUIRED'; END IF;
 IF t>=o.expires_at THEN RETURN 'OTP_EXPIRED'; END IF;
 IF o.failures>=5 THEN RETURN 'OTP_LOCKED'; END IF;
 IF NOT credit.same_otp_verifier(candidate,o.verifier) THEN
  UPDATE credit.agreement_otp SET failures=failures+1 WHERE challenge_id=cid;
  RETURN 'OTP_INVALID';
 END IF;
 UPDATE credit.agreement_otp SET verified_at=coalesce(verified_at,t) WHERE challenge_id=cid;
 RETURN 'VERIFIED';
END $$;
CREATE FUNCTION credit.activate_application(actor uuid,aid uuid,cid uuid,cv uuid)
RETURNS SETOF credit.loan_application LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
DECLARE a credit.loan_application%ROWTYPE; o credit.agreement_otp%ROWTYPE; t timestamptz; d date;
 contract uuid:=gen_random_uuid(); cash uuid:=gen_random_uuid(); principal uuid:=gen_random_uuid(); deposit uuid:=gen_random_uuid();
BEGIN
 a:=credit.lock_customer_application(actor,aid);
 SELECT * INTO o FROM credit.agreement_otp WHERE challenge_id=cid AND application_id=aid FOR UPDATE;
 IF a.conditions_version IS DISTINCT FROM cv THEN RAISE EXCEPTION 'CREDIT_TERMS_CHANGED'; END IF;
 IF a.status='ACTIVATED' AND o.consumed_at IS NOT NULL AND o.member_id=actor THEN RETURN NEXT a; RETURN; END IF;
 IF a.status<>'AGREED' THEN RAISE EXCEPTION 'CREDIT_APPLICATION_STATE_CONFLICT'; END IF;
 PERFORM member_id FROM credit.test_member WHERE member_id=actor FOR UPDATE;
 IF EXISTS(SELECT 1 FROM credit.loan_contract WHERE member_id=actor AND status='ACTIVE') THEN RAISE EXCEPTION 'CREDIT_ACTIVE_CONTRACT_EXISTS'; END IF;
 IF o.challenge_id IS NULL OR o.member_id<>actor OR o.conditions_version<>cv OR o.verified_at IS NULL OR o.consumed_at IS NOT NULL OR o.failures>=5
 OR cid IS DISTINCT FROM(SELECT challenge_id FROM credit.agreement_otp WHERE application_id=aid ORDER BY issued_at DESC LIMIT 1) THEN RAISE EXCEPTION 'CREDIT_OTP_REQUIRED'; END IF;
 PERFORM credit.require_workflow_eligibility(actor);
 t:=clock_timestamp(); d:=(t AT TIME ZONE 'Asia/Seoul')::date;
 IF t>=o.expires_at THEN RAISE EXCEPTION 'CREDIT_OTP_EXPIRED'; END IF;
 UPDATE credit.agreement_otp SET consumed_at=t WHERE challenge_id=cid;
 INSERT INTO credit.customer_account(account_id,member_id,account_no,account_kind,status)
 VALUES(cash,actor,'CRTEST-'||replace(cash::text,'-',''),'CASH','ACTIVE');
 INSERT INTO credit.ledger_account(ledger_account_id,code,account_class,normal_side)
 VALUES(principal,'CREDIT-'||principal::text,'ASSET','DEBIT');
 INSERT INTO credit.ledger_account(ledger_account_id,code,customer_account_id,account_class,normal_side)
 VALUES(deposit,'CREDIT-'||deposit::text,cash,'LIABILITY','CREDIT');
 INSERT INTO credit.loan_contract(contract_id,member_id,principal_ledger_account_id,agreed_limit,status,start_date,maturity_date,annual_rate,payment_day,created_at,updated_at)
 VALUES(contract,actor,principal,a.approved_limit,'ACTIVE',d,(d+interval '1 year')::date,a.approved_rate,a.payment_day,t,t);
 INSERT INTO credit.contract_payout VALUES(contract,cash,deposit);
 -- No repayment clearance is inferred from the missing interest engine. Local fixture setup is separate.
 UPDATE credit.loan_application SET status='ACTIVATED',contract_id=contract,updated_at=t WHERE application_id=aid RETURNING * INTO a;
 RETURN NEXT a;
END $$;
REVOKE ALL ON credit.agreement_terms,credit.application_consent,credit.agreement_otp FROM PUBLIC,fink_credit_app;
GRANT SELECT ON credit.agreement_terms,credit.application_consent TO fink_credit_app;
-- Only metadata can be read; verifier/secret material never leaves the DB functions.
GRANT SELECT(challenge_id,application_id,member_id,conditions_version,terms_version,expires_at,issued_at,failures,verified_at,consumed_at) ON credit.agreement_otp TO fink_credit_app;
REVOKE ALL ON FUNCTION credit.lock_customer_application(uuid,uuid),credit.accept_terms(uuid,uuid,uuid,text),
 credit.issue_agreement_otp(uuid,uuid,uuid,text),credit.verify_agreement_otp(uuid,uuid,uuid,text),credit.activate_application(uuid,uuid,uuid,uuid) FROM PUBLIC;
REVOKE ALL ON FUNCTION credit.same_otp_verifier(text,text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION credit.accept_terms(uuid,uuid,uuid,text),credit.issue_agreement_otp(uuid,uuid,uuid,text),
 credit.verify_agreement_otp(uuid,uuid,uuid,text),credit.activate_application(uuid,uuid,uuid,uuid) TO fink_credit_app;
