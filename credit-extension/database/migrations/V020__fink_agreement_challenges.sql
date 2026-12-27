-- Unapplied: isolated verification only until development migration approval.
DO $$ BEGIN
 IF current_database()<>'fink_credit_dev' OR current_user<>'fink_credit_migrator' OR inet_server_port()<>15432
 OR host(inet_server_addr())<>'127.0.0.1' OR NOT EXISTS(SELECT 1 FROM credit_guard.environment_marker WHERE singleton AND project_code='credit-extension-dev-v1')
 THEN RAISE EXCEPTION 'CREDIT_DATABASE_IDENTITY_REJECTED';END IF;
END $$;
CREATE TABLE credit.fink_terms(
 terms_version text PRIMARY KEY,body text NOT NULL,active boolean NOT NULL DEFAULT true
);
INSERT INTO credit.fink_terms VALUES('FINK-EDU-CREDIT-2026-01',
 'Educational Fink overdraft agreement. Conditions are bound to the approved application version. The one-year term begins on genuine activation. SMS is additional possession verification, not bank certificate signing or income verification. Funds and activation remain blocked until approved platform dependencies are ready.',true);
CREATE TABLE credit.fink_consent(
 application_id uuid PRIMARY KEY REFERENCES credit.fink_application_binding(application_id),
 identity_id uuid NOT NULL REFERENCES credit.fink_party(identity_id),conditions_version uuid NOT NULL,
 terms_version text NOT NULL REFERENCES credit.fink_terms(terms_version),
 approved_limit numeric NOT NULL,approved_rate numeric NOT NULL,payment_day integer NOT NULL,
 consented_at timestamptz NOT NULL DEFAULT clock_timestamp()
);
CREATE TRIGGER tr_fink_consent_immutable BEFORE UPDATE OR DELETE ON credit.fink_consent FOR EACH ROW EXECUTE FUNCTION credit.immutable_workflow_history();
CREATE TABLE credit.fink_otp(
 challenge_id uuid PRIMARY KEY,application_id uuid NOT NULL REFERENCES credit.fink_consent(application_id),
 identity_id uuid NOT NULL REFERENCES credit.fink_party(identity_id),conditions_version uuid NOT NULL,terms_version text NOT NULL,
 purpose text NOT NULL DEFAULT 'FINK_CREDIT_AGREEMENT' CHECK(purpose='FINK_CREDIT_AGREEMENT'),
 verifier text NOT NULL CHECK(verifier ~ '^[0-9a-f]{64}$'),
 delivery_state text NOT NULL DEFAULT 'PENDING' CHECK(delivery_state IN('PENDING','SENT','UNKNOWN','FAILED')),
 issued_at timestamptz NOT NULL DEFAULT clock_timestamp(),expires_at timestamptz NOT NULL,
 failures integer NOT NULL DEFAULT 0 CHECK(failures BETWEEN 0 AND 5),verified_at timestamptz,consumed_at timestamptz,
 CHECK(expires_at=issued_at+interval '5 minutes'),CHECK(consumed_at IS NULL OR verified_at IS NOT NULL)
);
CREATE INDEX ix_fink_otp_latest ON credit.fink_otp(application_id,issued_at DESC,challenge_id);
CREATE FUNCTION credit.fink_customer_subject(actor uuid) RETURNS bigint LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
DECLARE s bigint;
BEGIN SELECT i.subject INTO s FROM credit.fink_identity i JOIN credit.fink_party p USING(identity_id) WHERE i.identity_id=actor AND i.kind='CUSTOMER' AND i.issuer='fink-server1';
 IF s IS NULL THEN RAISE EXCEPTION 'CREDIT_FORBIDDEN';END IF;RETURN s;END $$;
CREATE FUNCTION credit.fink_accept_consent(actor uuid,aid uuid,cv uuid,tv text,expires timestamptz)
RETURNS void LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
DECLARE a credit.loan_application%ROWTYPE;
BEGIN
 SELECT * INTO a FROM credit.loan_application WHERE application_id=aid AND member_id=actor FOR UPDATE;
 IF NOT FOUND OR NOT EXISTS(SELECT 1 FROM credit.fink_application_binding WHERE application_id=aid AND identity_id=actor) THEN RAISE EXCEPTION 'CREDIT_FORBIDDEN';END IF;
 IF expires IS NULL OR expires<=clock_timestamp() OR expires>clock_timestamp()+interval '30 seconds' THEN RAISE EXCEPTION 'CREDIT_FORBIDDEN';END IF;
 IF a.status NOT IN('APPROVED','AGREED') OR a.conditions_version IS DISTINCT FROM cv OR NOT EXISTS(SELECT 1 FROM credit.fink_terms WHERE terms_version=tv AND active) THEN RAISE EXCEPTION 'CREDIT_TERMS_CHANGED';END IF;
 IF EXISTS(SELECT 1 FROM credit.fink_consent WHERE application_id=aid AND (conditions_version<>cv OR terms_version<>tv)) THEN RAISE EXCEPTION 'CREDIT_TERMS_CHANGED';END IF;
 INSERT INTO credit.fink_consent(application_id,identity_id,conditions_version,terms_version,approved_limit,approved_rate,payment_day)
 VALUES(aid,actor,cv,tv,a.approved_limit,a.approved_rate,a.payment_day) ON CONFLICT DO NOTHING;
 UPDATE credit.loan_application SET status='AGREED',updated_at=clock_timestamp() WHERE application_id=aid;
END $$;
CREATE FUNCTION credit.fink_issue_otp(actor uuid,aid uuid,cid uuid,hash text,expires timestamptz)
RETURNS TABLE(challenge_id uuid,expires_at timestamptz) LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
DECLARE a credit.loan_application%ROWTYPE;c credit.fink_consent%ROWTYPE;t timestamptz;
BEGIN
 SELECT * INTO a FROM credit.loan_application WHERE application_id=aid AND member_id=actor FOR UPDATE;
 SELECT * INTO c FROM credit.fink_consent WHERE application_id=aid AND identity_id=actor;
 t:=clock_timestamp();
 IF a.application_id IS NULL OR c.application_id IS NULL OR expires IS NULL OR expires<=t OR expires>t+interval '30 seconds' THEN RAISE EXCEPTION 'CREDIT_FORBIDDEN';END IF;
 IF a.status<>'AGREED' OR c.conditions_version<>a.conditions_version THEN RAISE EXCEPTION 'CREDIT_TERMS_CHANGED';END IF;
 IF EXISTS(SELECT 1 FROM credit.fink_otp o WHERE o.application_id=aid AND t-o.issued_at<interval '30 seconds') THEN RAISE EXCEPTION 'CREDIT_OTP_RESEND_LIMIT';END IF;
 INSERT INTO credit.fink_otp(challenge_id,application_id,identity_id,conditions_version,terms_version,verifier,issued_at,expires_at)
 VALUES(cid,aid,actor,c.conditions_version,c.terms_version,hash,t,t+interval '5 minutes');
 RETURN QUERY SELECT o.challenge_id,o.expires_at FROM credit.fink_otp o WHERE o.challenge_id=cid;
END $$;
CREATE FUNCTION credit.fink_otp_delivery(cid uuid,s text) RETURNS void LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
BEGIN
 IF s NOT IN('SENT','UNKNOWN','FAILED') THEN RAISE EXCEPTION 'CREDIT_INVALID_INPUT';END IF;
 UPDATE credit.fink_otp SET delivery_state=s WHERE challenge_id=cid AND delivery_state='PENDING' AND expires_at>clock_timestamp();
 IF NOT FOUND THEN RAISE EXCEPTION 'CREDIT_OTP_DELIVERY_UNCONFIRMED';END IF;
END $$;
CREATE FUNCTION credit.fink_verify_otp(actor uuid,aid uuid,cid uuid,candidate text,expires timestamptz,consume boolean DEFAULT false)
RETURNS text LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
DECLARE o credit.fink_otp%ROWTYPE;a credit.loan_application%ROWTYPE;t timestamptz;
BEGIN
 SELECT * INTO a FROM credit.loan_application WHERE application_id=aid AND member_id=actor FOR UPDATE;
 SELECT * INTO o FROM credit.fink_otp WHERE challenge_id=cid AND application_id=aid AND identity_id=actor FOR UPDATE;t:=clock_timestamp();
 IF a.application_id IS NULL OR o.challenge_id IS NULL OR expires IS NULL OR expires<=t OR expires>t+interval '30 seconds' THEN RETURN 'FORBIDDEN';END IF;
 IF o.consumed_at IS NOT NULL THEN RETURN 'OTP_USED';END IF;
 IF a.status<>'AGREED' OR o.conditions_version<>a.conditions_version OR o.delivery_state<>'SENT'
 OR cid IS DISTINCT FROM(SELECT challenge_id FROM credit.fink_otp WHERE application_id=aid ORDER BY issued_at DESC,challenge_id DESC LIMIT 1) THEN RETURN 'OTP_REQUIRED';END IF;
 IF t>=o.expires_at THEN RETURN 'OTP_EXPIRED';END IF;
 IF o.failures>=5 THEN RETURN 'OTP_LOCKED';END IF;
 IF consume THEN
  IF o.verified_at IS NULL THEN RETURN 'OTP_REQUIRED';END IF;
  UPDATE credit.fink_otp SET consumed_at=t WHERE challenge_id=cid;RETURN 'CONSUMED';
 END IF;
 IF NOT credit.same_otp_verifier(candidate,o.verifier) THEN UPDATE credit.fink_otp SET failures=failures+1 WHERE challenge_id=cid;RETURN 'OTP_INVALID';END IF;
 UPDATE credit.fink_otp SET verified_at=coalesce(verified_at,t) WHERE challenge_id=cid;RETURN 'VERIFIED';
END $$;
REVOKE ALL ON credit.fink_terms,credit.fink_consent,credit.fink_otp FROM PUBLIC,fink_credit_app;
GRANT SELECT ON credit.fink_terms,credit.fink_consent TO fink_credit_app;
GRANT SELECT(challenge_id,application_id,identity_id,conditions_version,terms_version,purpose,delivery_state,issued_at,expires_at,failures,verified_at,consumed_at) ON credit.fink_otp TO fink_credit_app;
REVOKE ALL ON FUNCTION credit.fink_customer_subject(uuid),credit.fink_accept_consent(uuid,uuid,uuid,text,timestamptz),credit.fink_issue_otp(uuid,uuid,uuid,text,timestamptz),credit.fink_otp_delivery(uuid,text),credit.fink_verify_otp(uuid,uuid,uuid,text,timestamptz,boolean) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION credit.fink_customer_subject(uuid),credit.fink_accept_consent(uuid,uuid,uuid,text,timestamptz),credit.fink_issue_otp(uuid,uuid,uuid,text,timestamptz),credit.fink_otp_delivery(uuid,text),credit.fink_verify_otp(uuid,uuid,uuid,text,timestamptz,boolean) TO fink_credit_app;
