DO $$ BEGIN
 IF current_database()<>'fink_credit_dev' OR current_user<>'fink_credit_migrator' OR inet_server_port()<>15432
 OR host(inet_server_addr())<>'127.0.0.1' OR NOT EXISTS(SELECT 1 FROM credit_guard.environment_marker WHERE singleton AND project_code='credit-extension-dev-v1')
 THEN RAISE EXCEPTION 'CREDIT_DATABASE_IDENTITY_REJECTED';END IF;
END $$;
-- Reuse the existing extension history, rather than impersonating a demo member/staff.
ALTER TABLE credit.contract_extension DROP CONSTRAINT contract_extension_member_id_fkey;
ALTER TABLE credit.contract_extension ADD FOREIGN KEY(member_id) REFERENCES credit.party(party_id);
ALTER TABLE credit.contract_extension DROP CONSTRAINT contract_extension_staff_id_fkey;
ALTER TABLE credit.contract_extension ADD FOREIGN KEY(staff_id) REFERENCES credit.party(party_id);
ALTER TABLE credit.extension_otp ADD COLUMN contact_version text CHECK(contact_version ~ '^[a-f0-9]{64}$'),
 ADD COLUMN delivery_state text NOT NULL DEFAULT 'UNKNOWN' CHECK(delivery_state IN('PENDING','SENT','FAILED','UNKNOWN')),
 ADD COLUMN purpose text NOT NULL DEFAULT 'CREDIT_EXTENSION' CHECK(purpose IN('CREDIT_EXTENSION','FINK_CREDIT_EXTENSION'));
CREATE TABLE credit.fink_extension_consent(
 extension_id uuid PRIMARY KEY REFERENCES credit.contract_extension,identity_id uuid NOT NULL REFERENCES credit.fink_party,
 conditions_version uuid NOT NULL,annual_rate numeric NOT NULL,old_maturity date NOT NULL,new_maturity date NOT NULL,
 terms_version text NOT NULL DEFAULT 'FINK_EXTENSION_V1',consented_at timestamptz NOT NULL DEFAULT clock_timestamp()
);
REVOKE ALL ON credit.fink_extension_consent FROM PUBLIC,fink_credit_app;
GRANT SELECT ON credit.fink_extension_consent TO fink_credit_app;
CREATE TRIGGER tr_fink_extension_consent BEFORE UPDATE OR DELETE ON credit.fink_extension_consent FOR EACH ROW EXECUTE FUNCTION credit.immutable_workflow_history();
CREATE FUNCTION credit.guard_live_extension_history() RETURNS trigger LANGUAGE plpgsql SET search_path=pg_catalog,credit,pg_temp AS $$
DECLARE party_source text;
BEGIN
 SELECT p.source INTO party_source FROM credit.party p WHERE p.party_id=CASE WHEN TG_OP='DELETE' THEN OLD.member_id ELSE NEW.member_id END;
 IF party_source='FINK' THEN
  IF TG_OP='DELETE' OR current_user<>'fink_credit_migrator' THEN RAISE EXCEPTION 'CREDIT_EXTENSION_STATE_CONFLICT';END IF;
  IF TG_OP='UPDATE' THEN
   IF OLD.status IN('APPLIED','REJECTED') OR ROW(NEW.extension_id,NEW.contract_id,NEW.member_id,NEW.old_maturity,NEW.new_maturity,NEW.created_at) IS DISTINCT FROM ROW(OLD.extension_id,OLD.contract_id,OLD.member_id,OLD.old_maturity,OLD.new_maturity,OLD.created_at)
   OR NOT((OLD.status='REQUESTED' AND NEW.status IN('APPROVED','REJECTED')) OR(OLD.status='APPROVED' AND NEW.status='AGREED') OR(OLD.status='AGREED' AND NEW.status IN('AGREED','APPLIED')))
   OR(OLD.status<>'REQUESTED' AND ROW(NEW.annual_rate,NEW.conditions_version,NEW.staff_id,NEW.reason) IS DISTINCT FROM ROW(OLD.annual_rate,OLD.conditions_version,OLD.staff_id,OLD.reason))
   THEN RAISE EXCEPTION 'CREDIT_EXTENSION_STATE_CONFLICT';END IF;
  ELSIF NEW.status<>'REQUESTED' THEN RAISE EXCEPTION 'CREDIT_EXTENSION_STATE_CONFLICT';END IF;
  IF NEW.status<>'REQUESTED' AND NOT EXISTS(SELECT 1 FROM credit.party WHERE party_id=NEW.staff_id AND source='FINK' AND kind='STAFF') THEN RAISE EXCEPTION 'CREDIT_FORBIDDEN';END IF;
  IF NEW.status IN('AGREED','APPLIED') AND NOT EXISTS(SELECT 1 FROM credit.fink_extension_consent WHERE extension_id=NEW.extension_id AND identity_id=NEW.member_id AND conditions_version=NEW.conditions_version AND annual_rate=NEW.annual_rate AND old_maturity=NEW.old_maturity AND new_maturity=NEW.new_maturity) THEN RAISE EXCEPTION 'CREDIT_TERMS_CHANGED';END IF;
 END IF;
 IF TG_OP='DELETE' THEN RETURN OLD;ELSE RETURN NEW;END IF;
END $$;
CREATE TRIGGER tr_fink_extension_history BEFORE INSERT OR UPDATE OR DELETE ON credit.contract_extension FOR EACH ROW EXECUTE FUNCTION credit.guard_live_extension_history();
CREATE FUNCTION credit.require_live_extension(actor uuid,cid uuid,s jsonb,expires timestamptz) RETURNS void
LANGUAGE plpgsql SET search_path=pg_catalog,credit,pg_temp AS $$
DECLARE c credit.loan_contract%ROWTYPE;account bigint;
BEGIN
 SELECT * INTO c FROM credit.loan_contract WHERE contract_id=cid AND member_id=actor FOR UPDATE;
 SELECT external_account_id INTO account FROM credit.fink_bank_account WHERE contract_id=cid;
 IF c.contract_id IS NULL OR account IS NULL OR expires IS NULL OR expires<=clock_timestamp() OR expires>clock_timestamp()+interval '30 seconds' THEN RAISE EXCEPTION 'CREDIT_FORBIDDEN';END IF;
 IF c.status<>'ACTIVE' OR credit.effective_maturity(cid)<=(clock_timestamp() AT TIME ZONE 'Asia/Seoul')::date OR EXISTS(SELECT 1 FROM credit.contract_closure WHERE contract_id=cid) THEN RAISE EXCEPTION 'CREDIT_EXTENSION_NOT_ELIGIBLE';END IF;
 PERFORM credit.live_finance_barrier(cid);PERFORM credit.require_finance_ready(cid);PERFORM credit.require_live_snapshot(actor,account,s,true);
 IF EXISTS(SELECT 1 FROM credit.invoice_balance WHERE contract_id=cid AND collection_authorized AND effective_due<(clock_timestamp() AT TIME ZONE 'Asia/Seoul')::date AND normal_unpaid+overdue_unpaid>0) THEN RAISE EXCEPTION 'CREDIT_DELINQUENT';END IF;
END $$;
CREATE FUNCTION credit.request_live_extension(actor uuid,cid uuid,s jsonb,expires timestamptz) RETURNS SETOF credit.contract_extension
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
DECLARE e credit.contract_extension%ROWTYPE;m date;
BEGIN
 PERFORM credit.require_live_extension(actor,cid,s,expires);m:=credit.effective_maturity(cid);
 IF EXISTS(SELECT 1 FROM credit.contract_extension WHERE contract_id=cid AND status IN('REQUESTED','APPROVED','AGREED')) THEN RAISE EXCEPTION 'CREDIT_EXTENSION_STATE_CONFLICT';END IF;
 INSERT INTO credit.contract_extension(contract_id,member_id,status,old_maturity,new_maturity) VALUES(cid,actor,'REQUESTED',m,(m+interval '1 year')::date) RETURNING * INTO e;RETURN NEXT e;
END $$;
CREATE FUNCTION credit.decide_live_extension(staff uuid,eid uuid,yes boolean,rate numeric,why text,authorized boolean,expires timestamptz)
RETURNS SETOF credit.contract_extension LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
DECLARE e credit.contract_extension%ROWTYPE;cid uuid;
BEGIN
 PERFORM credit.enroll_fink_actor(staff);
 IF authorized IS DISTINCT FROM true OR NOT EXISTS(SELECT 1 FROM credit.party WHERE party_id=staff AND source='FINK' AND kind='STAFF') THEN RAISE EXCEPTION 'CREDIT_FORBIDDEN';END IF;
 SELECT contract_id INTO cid FROM credit.contract_extension WHERE extension_id=eid;
 PERFORM contract_id FROM credit.loan_contract WHERE contract_id=cid FOR UPDATE;
 SELECT * INTO e FROM credit.contract_extension WHERE extension_id=eid FOR UPDATE;
 IF NOT EXISTS(SELECT 1 FROM credit.fink_bank_account WHERE contract_id=cid) OR e.status IS DISTINCT FROM 'REQUESTED' OR yes IS NULL OR why IS NULL OR length(btrim(why)) NOT BETWEEN 1 AND 1000 OR(yes AND(rate IS NULL OR rate NOT BETWEEN 0 AND .12 OR rate<>trunc(rate,12))) THEN RAISE EXCEPTION 'CREDIT_EXTENSION_STATE_CONFLICT';END IF;
 IF expires IS NULL OR expires<=clock_timestamp() OR expires>clock_timestamp()+interval '30 seconds' THEN RAISE EXCEPTION 'CREDIT_FORBIDDEN';END IF;
 UPDATE credit.contract_extension SET status=CASE WHEN yes THEN 'APPROVED' ELSE 'REJECTED' END,annual_rate=CASE WHEN yes THEN rate END,staff_id=staff,reason=why,conditions_version=gen_random_uuid() WHERE extension_id=eid RETURNING * INTO e;RETURN NEXT e;
END $$;
CREATE FUNCTION credit.consent_live_extension(actor uuid,eid uuid,cv uuid,expires timestamptz) RETURNS void
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
DECLARE e credit.contract_extension%ROWTYPE;
BEGIN
 SELECT * INTO e FROM credit.contract_extension WHERE extension_id=eid AND member_id=actor FOR UPDATE;
 IF e.extension_id IS NULL OR NOT EXISTS(SELECT 1 FROM credit.fink_bank_account WHERE contract_id=e.contract_id) OR expires IS NULL OR expires<=clock_timestamp() OR expires>clock_timestamp()+interval '30 seconds' THEN RAISE EXCEPTION 'CREDIT_FORBIDDEN';END IF;
 IF e.status NOT IN('APPROVED','AGREED') OR e.conditions_version IS DISTINCT FROM cv THEN RAISE EXCEPTION 'CREDIT_TERMS_CHANGED';END IF;
 INSERT INTO credit.fink_extension_consent(extension_id,identity_id,conditions_version,annual_rate,old_maturity,new_maturity) VALUES(eid,actor,cv,e.annual_rate,e.old_maturity,e.new_maturity) ON CONFLICT DO NOTHING;
 UPDATE credit.contract_extension SET status='AGREED',agreed_at=coalesce(agreed_at,clock_timestamp()) WHERE extension_id=eid;
END $$;
CREATE FUNCTION credit.issue_live_extension_otp(actor uuid,eid uuid,challenge uuid,hash text,s jsonb,expires timestamptz) RETURNS timestamptz
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
DECLARE e credit.contract_extension%ROWTYPE;t timestamptz;
BEGIN
 SELECT * INTO e FROM credit.contract_extension WHERE extension_id=eid AND member_id=actor;
 PERFORM credit.require_live_extension(actor,e.contract_id,s,expires);
 SELECT * INTO e FROM credit.contract_extension WHERE extension_id=eid FOR UPDATE;t:=clock_timestamp();
 IF e.status<>'AGREED' OR NOT EXISTS(SELECT 1 FROM credit.fink_extension_consent WHERE extension_id=eid AND identity_id=actor AND conditions_version=e.conditions_version)
 OR s->>'contactVersion' IS NULL OR s->>'contactVersion' !~ '^[a-f0-9]{64}$' THEN RAISE EXCEPTION 'CREDIT_TERMS_CHANGED';END IF;
 IF EXISTS(SELECT 1 FROM credit.extension_otp WHERE extension_id=eid AND t-issued_at<interval '30 seconds') THEN RAISE EXCEPTION 'CREDIT_OTP_RESEND_LIMIT';END IF;
 INSERT INTO credit.extension_otp(challenge_id,extension_id,conditions_version,verifier,issued_at,expires_at,contact_version,delivery_state,purpose)
 VALUES(challenge,eid,e.conditions_version,hash,t,t+interval '5 minutes',s->>'contactVersion','PENDING','FINK_CREDIT_EXTENSION');RETURN t+interval '5 minutes';
END $$;
CREATE FUNCTION credit.live_extension_delivery(challenge uuid,next_state text) RETURNS void LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
BEGIN
 IF next_state NOT IN('SENT','UNKNOWN','FAILED') THEN RAISE EXCEPTION 'CREDIT_INVALID_INPUT';END IF;
 UPDATE credit.extension_otp SET delivery_state=next_state WHERE challenge_id=challenge AND purpose='FINK_CREDIT_EXTENSION' AND delivery_state='PENDING';
 IF NOT FOUND THEN RAISE EXCEPTION 'CREDIT_OTP_DELIVERY_UNCONFIRMED';END IF;
END $$;
CREATE FUNCTION credit.verify_live_extension_otp(actor uuid,eid uuid,challenge uuid,candidate text,s jsonb,expires timestamptz) RETURNS text
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
DECLARE e credit.contract_extension%ROWTYPE;o credit.extension_otp%ROWTYPE;
BEGIN
 SELECT * INTO e FROM credit.contract_extension WHERE extension_id=eid AND member_id=actor;
 PERFORM credit.require_live_snapshot(actor,(SELECT external_account_id FROM credit.fink_bank_account WHERE contract_id=e.contract_id),s,false);
 SELECT * INTO e FROM credit.contract_extension WHERE extension_id=eid FOR UPDATE;
 SELECT * INTO o FROM credit.extension_otp WHERE challenge_id=challenge AND extension_id=eid FOR UPDATE;
 IF expires IS NULL OR expires<=clock_timestamp() OR expires>clock_timestamp()+interval '30 seconds' THEN RETURN 'FORBIDDEN';END IF;
 IF o.consumed_at IS NOT NULL THEN RETURN 'OTP_USED';END IF;
 IF e.status<>'AGREED' OR o.challenge_id IS NULL OR o.conditions_version<>e.conditions_version OR o.purpose<>'FINK_CREDIT_EXTENSION' OR o.delivery_state<>'SENT' OR challenge IS DISTINCT FROM(SELECT challenge_id FROM credit.extension_otp WHERE extension_id=eid ORDER BY issued_at DESC,challenge_id DESC LIMIT 1) THEN RETURN 'OTP_REQUIRED';END IF;
 IF o.contact_version IS DISTINCT FROM s->>'contactVersion' THEN RETURN 'CONTACT_CHANGED';END IF;
 IF o.expires_at<=clock_timestamp() THEN RETURN 'OTP_EXPIRED';END IF;IF o.failures>=5 THEN RETURN 'OTP_LOCKED';END IF;
 IF NOT credit.same_otp_verifier(candidate,o.verifier) THEN UPDATE credit.extension_otp SET failures=failures+1 WHERE challenge_id=challenge;RETURN 'OTP_INVALID';END IF;
 UPDATE credit.extension_otp SET verified_at=coalesce(verified_at,clock_timestamp()) WHERE challenge_id=challenge;RETURN 'VERIFIED';
END $$;
CREATE FUNCTION credit.apply_live_extension(actor uuid,eid uuid,cv uuid,challenge uuid,s jsonb,expires timestamptz) RETURNS SETOF credit.contract_extension
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
DECLARE e credit.contract_extension%ROWTYPE;o credit.extension_otp%ROWTYPE;
BEGIN
 SELECT * INTO e FROM credit.contract_extension WHERE extension_id=eid AND member_id=actor;
 IF e.status='APPLIED' AND e.conditions_version=cv AND EXISTS(SELECT 1 FROM credit.extension_otp WHERE challenge_id=challenge AND extension_id=eid AND consumed_at IS NOT NULL) THEN RETURN NEXT e;RETURN;END IF;
 PERFORM credit.require_live_extension(actor,e.contract_id,s,expires);
 SELECT * INTO e FROM credit.contract_extension WHERE extension_id=eid FOR UPDATE;SELECT * INTO o FROM credit.extension_otp WHERE challenge_id=challenge AND extension_id=eid FOR UPDATE;
 IF e.status<>'AGREED' OR e.conditions_version IS DISTINCT FROM cv OR e.old_maturity<>credit.effective_maturity(e.contract_id)
 OR o.challenge_id IS NULL OR o.conditions_version IS DISTINCT FROM cv OR o.verified_at IS NULL OR o.consumed_at IS NOT NULL OR o.delivery_state<>'SENT' OR o.purpose<>'FINK_CREDIT_EXTENSION' OR o.contact_version IS DISTINCT FROM s->>'contactVersion'
 OR o.failures>=5 OR o.expires_at<=clock_timestamp() OR challenge IS DISTINCT FROM(SELECT challenge_id FROM credit.extension_otp WHERE extension_id=eid ORDER BY issued_at DESC,challenge_id DESC LIMIT 1)
 THEN RAISE EXCEPTION 'CREDIT_OTP_REQUIRED';END IF;
 UPDATE credit.extension_otp SET consumed_at=clock_timestamp() WHERE challenge_id=challenge;
 INSERT INTO credit.contract_rate_history(contract_id,effective_date,annual_rate,source,reason) VALUES(e.contract_id,e.old_maturity,e.annual_rate,'LEGACY_TOTAL','Approved FINK extension '||eid::text);
 UPDATE credit.fink_debit_mandate SET state='REVOKED',revoked_at=clock_timestamp() WHERE contract_id=e.contract_id AND state<>'REVOKED';
 UPDATE credit.contract_extension SET status='APPLIED',applied_at=clock_timestamp() WHERE extension_id=eid RETURNING * INTO e;RETURN NEXT e;
END $$;
CREATE FUNCTION credit.request_live_closure(actor uuid,cid uuid,expires timestamptz) RETURNS void
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
DECLARE c credit.loan_contract%ROWTYPE;
BEGIN
 SELECT * INTO c FROM credit.loan_contract WHERE contract_id=cid AND member_id=actor FOR UPDATE;
 IF c.contract_id IS NULL OR NOT EXISTS(SELECT 1 FROM credit.fink_bank_account WHERE contract_id=cid) OR expires IS NULL OR expires<=clock_timestamp() OR expires>clock_timestamp()+interval '30 seconds' THEN RAISE EXCEPTION 'CREDIT_FORBIDDEN';END IF;
 IF c.status='CLOSED' THEN RETURN;END IF;
 PERFORM credit.live_finance_barrier(cid);PERFORM credit.require_finance_ready(cid);
 IF c.used_principal<>0 OR EXISTS(SELECT 1 FROM credit.invoice_balance WHERE contract_id=cid AND normal_unpaid+overdue_unpaid>0)
 OR EXISTS(SELECT 1 FROM credit.contract_extension WHERE contract_id=cid AND status IN('REQUESTED','APPROVED','AGREED')) THEN RAISE EXCEPTION 'CREDIT_CLOSURE_OBLIGATIONS';END IF;
 INSERT INTO credit.contract_closure(contract_id,requested_date,status) VALUES(cid,(clock_timestamp() AT TIME ZONE 'Asia/Seoul')::date,'REQUESTED') ON CONFLICT DO NOTHING;
END $$;
CREATE FUNCTION credit.complete_live_closure(cid uuid) RETURNS void LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
DECLARE c credit.loan_contract%ROWTYPE;r credit.contract_closure%ROWTYPE;t timestamptz;expected jsonb;fraction numeric;
BEGIN
 SELECT * INTO c FROM credit.loan_contract WHERE contract_id=cid FOR UPDATE;SELECT * INTO r FROM credit.contract_closure WHERE contract_id=cid FOR UPDATE;
 IF r.status='CLOSED' AND c.status='CLOSED' THEN RETURN;END IF;
 PERFORM credit.live_finance_barrier(cid);PERFORM credit.require_finance_ready(cid);
 IF r.contract_id IS NULL OR c.status<>'ACTIVE' OR c.used_principal<>0 OR NOT EXISTS(SELECT 1 FROM credit.fink_bank_account WHERE contract_id=cid)
 OR NOT EXISTS(SELECT 1 FROM credit.interest_invoice WHERE contract_id=cid AND period_end=r.requested_date+1)
 OR EXISTS(SELECT 1 FROM credit.invoice_balance WHERE contract_id=cid AND normal_unpaid+overdue_unpaid>0)
 OR EXISTS(SELECT 1 FROM credit.contract_extension WHERE contract_id=cid AND status IN('REQUESTED','APPROVED','AGREED')) THEN RAISE EXCEPTION 'CREDIT_CLOSURE_OBLIGATIONS';END IF;
 SELECT normal_carry_out+overdue_carry_out INTO fraction FROM credit.interest_invoice WHERE contract_id=cid ORDER BY period_end DESC LIMIT 1;
 t:=clock_timestamp();expected:=to_jsonb(c)||jsonb_build_object('status','CLOSED','version',c.version+1,'updated_at',t);
 INSERT INTO credit_funding_guard.contract_write(contract_id,before_state,after_state) VALUES(cid,to_jsonb(c),expected);
 UPDATE credit.contract_closure SET status='CLOSED',closed_at=t,discarded_fraction=fraction WHERE contract_id=cid;
 UPDATE credit.fink_debit_mandate SET state='REVOKED',revoked_at=t WHERE contract_id=cid AND state<>'REVOKED';
 UPDATE credit.loan_contract SET status='CLOSED',version=version+1,updated_at=t WHERE contract_id=cid;
END $$;
GRANT SELECT(challenge_id,extension_id,conditions_version,issued_at,expires_at,failures,verified_at,consumed_at,contact_version,delivery_state,purpose) ON credit.extension_otp TO fink_credit_app;
REVOKE ALL ON FUNCTION credit.require_live_extension(uuid,uuid,jsonb,timestamptz) FROM PUBLIC,fink_credit_app;
REVOKE ALL ON FUNCTION credit.guard_live_extension_history() FROM PUBLIC,fink_credit_app;
REVOKE ALL ON FUNCTION credit.request_live_extension(uuid,uuid,jsonb,timestamptz),credit.decide_live_extension(uuid,uuid,boolean,numeric,text,boolean,timestamptz),credit.consent_live_extension(uuid,uuid,uuid,timestamptz),credit.issue_live_extension_otp(uuid,uuid,uuid,text,jsonb,timestamptz),credit.live_extension_delivery(uuid,text),credit.verify_live_extension_otp(uuid,uuid,uuid,text,jsonb,timestamptz),credit.apply_live_extension(uuid,uuid,uuid,uuid,jsonb,timestamptz),credit.request_live_closure(uuid,uuid,timestamptz),credit.complete_live_closure(uuid) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION credit.request_live_extension(uuid,uuid,jsonb,timestamptz),credit.decide_live_extension(uuid,uuid,boolean,numeric,text,boolean,timestamptz),credit.consent_live_extension(uuid,uuid,uuid,timestamptz),credit.issue_live_extension_otp(uuid,uuid,uuid,text,jsonb,timestamptz),credit.live_extension_delivery(uuid,text),credit.verify_live_extension_otp(uuid,uuid,uuid,text,jsonb,timestamptz),credit.apply_live_extension(uuid,uuid,uuid,uuid,jsonb,timestamptz),credit.request_live_closure(uuid,uuid,timestamptz),credit.complete_live_closure(uuid) TO fink_credit_app;
