DO $$ BEGIN
 IF current_database()<>'fink_credit_dev' OR current_user<>'fink_credit_migrator' OR inet_server_port()<>15432
 OR host(inet_server_addr())<>'127.0.0.1' OR NOT EXISTS(SELECT 1 FROM credit_guard.environment_marker WHERE singleton AND project_code='credit-extension-dev-v1')
 THEN RAISE EXCEPTION 'CREDIT_DATABASE_IDENTITY_REJECTED';END IF;
END $$;
CREATE TABLE credit_funding_guard.review_recovery(
 intent_id uuid NOT NULL REFERENCES credit.fink_funding_intent,transaction_id xid8 NOT NULL DEFAULT pg_current_xact_id(),
 staff_id uuid NOT NULL REFERENCES credit.party,reason text NOT NULL CHECK(length(btrim(reason)) BETWEEN 1 AND 1000),
 recovered_at timestamptz NOT NULL DEFAULT clock_timestamp(),PRIMARY KEY(intent_id,transaction_id)
);
REVOKE ALL ON credit_funding_guard.review_recovery FROM PUBLIC,fink_credit_app;
-- Original guard remains authoritative except this exact transaction-bound, owner-only recovery edge.
CREATE OR REPLACE FUNCTION credit.guard_fink_funding() RETURNS trigger LANGUAGE plpgsql SET search_path=pg_catalog,credit,pg_temp AS $$
BEGIN
 IF TG_OP='INSERT' THEN IF NEW.state<>'PREPARED' OR NEW.remote_reference IS NOT NULL OR NEW.local_journal_id IS NOT NULL THEN RAISE EXCEPTION 'CREDIT_FUNDING_INITIAL_STATE_REJECTED';END IF;RETURN NEW;END IF;
 IF TG_OP='DELETE' THEN RAISE EXCEPTION 'CREDIT_FUNDING_IMMUTABLE';END IF;
 IF OLD.state='REVIEW_REQUIRED' AND current_user='fink_credit_migrator' THEN
  IF EXISTS(SELECT 1 FROM credit_funding_guard.review_recovery r WHERE r.intent_id=OLD.intent_id AND r.transaction_id=pg_current_xact_id())
  AND NEW.state='REMOTE_UNKNOWN' AND NEW.lease_token IS NOT NULL AND NEW.lease_until>clock_timestamp()
  AND(to_jsonb(NEW)-ARRAY['state','lease_token','lease_until','last_error'])=(to_jsonb(OLD)-ARRAY['state','lease_token','lease_until','last_error']) THEN RETURN NEW;END IF;
 END IF;
 IF ROW(NEW.identity_id,NEW.contract_id,NEW.kind,NEW.request_key,NEW.amount,NEW.external_account_id,NEW.upstream_request_id,NEW.request_no)
 IS DISTINCT FROM ROW(OLD.identity_id,OLD.contract_id,OLD.kind,OLD.request_key,OLD.amount,OLD.external_account_id,OLD.upstream_request_id,OLD.request_no)
 OR(OLD.remote_reference IS NOT NULL AND NEW.remote_reference IS DISTINCT FROM OLD.remote_reference)
 OR(OLD.local_journal_id IS NOT NULL AND NEW.local_journal_id IS DISTINCT FROM OLD.local_journal_id) OR OLD.state IN('RECONCILED','REVIEW_REQUIRED') OR current_user<>'fink_credit_migrator'
 OR NOT(NEW.state=OLD.state OR(OLD.state='PREPARED' AND NEW.state IN('REMOTE_UNKNOWN','REMOTE_CONFIRMED','REVIEW_REQUIRED'))
 OR(OLD.state='REMOTE_UNKNOWN' AND NEW.state IN('REMOTE_CONFIRMED','REVIEW_REQUIRED')) OR(OLD.state='REMOTE_CONFIRMED' AND NEW.state IN('CREDIT_COMMITTED','REVIEW_REQUIRED'))
 OR(OLD.state='CREDIT_COMMITTED' AND NEW.state IN('RECONCILED','REVIEW_REQUIRED'))) THEN RAISE EXCEPTION 'CREDIT_FUNDING_TRANSITION_REJECTED';END IF;
 NEW.updated_at:=clock_timestamp();RETURN NEW;
END $$;
CREATE FUNCTION credit.recover_confirmed_live_funding(staff uuid,iid uuid,authorized boolean,expires timestamptz,why text,body text,sig bytea,kid text) RETURNS uuid
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
DECLARE i credit.fink_funding_intent%ROWTYPE;tok uuid:=gen_random_uuid();receipt jsonb;jid uuid;
BEGIN
 PERFORM credit.enroll_fink_actor(staff);
 IF authorized IS DISTINCT FROM true OR NOT EXISTS(SELECT 1 FROM credit.party WHERE party_id=staff AND source='FINK' AND kind='STAFF') OR why IS NULL OR length(btrim(why)) NOT BETWEEN 1 AND 1000 THEN RAISE EXCEPTION 'CREDIT_FORBIDDEN';END IF;
 SELECT * INTO i FROM credit.fink_funding_intent WHERE intent_id=iid;
 PERFORM contract_id FROM credit.loan_contract WHERE contract_id=i.contract_id FOR UPDATE;
 SELECT * INTO i FROM credit.fink_funding_intent WHERE intent_id=iid FOR UPDATE;
 IF i.intent_id IS NULL OR expires IS NULL OR expires<=clock_timestamp() OR expires>clock_timestamp()+interval '30 seconds' THEN RAISE EXCEPTION 'CREDIT_FORBIDDEN';END IF;
 IF i.state='RECONCILED' AND EXISTS(SELECT 1 FROM credit.fink_booking WHERE intent_id=iid AND state='SUCCEEDED') THEN SELECT coalesce(loan_journal,payment_journal,iid) INTO jid FROM credit.fink_booking WHERE intent_id=iid;RETURN jid;END IF;
 IF i.state<>'REVIEW_REQUIRED' OR NOT EXISTS(SELECT 1 FROM credit.fink_funding_command WHERE intent_id=iid) THEN RAISE EXCEPTION 'CREDIT_FUNDING_TRANSITION_REJECTED';END IF;
 INSERT INTO credit_funding_guard.review_recovery(intent_id,staff_id,reason) VALUES(iid,staff,btrim(why));
 UPDATE credit.fink_funding_intent SET state='REMOTE_UNKNOWN',lease_token=tok,lease_until=clock_timestamp()+interval '30 seconds',last_error='CONFIRMED_REVIEW_RECOVERY' WHERE intent_id=iid;
 -- Signature, full binding, approvalHash, financial booking and state commit are in THIS SAME transaction.
 -- An invalid/unconfirmed bank result rolls back even the temporary metadata transition above.
 receipt:=credit.accept_fink_bank_receipt(tok,iid,body,sig,kid);
 IF NOT EXISTS(SELECT 1 FROM credit.fink_funding_command WHERE intent_id=iid AND canonical_hash=receipt->>'approvalHash') THEN RAISE EXCEPTION 'CREDIT_BANK_RECEIPT_MISMATCH';END IF;
 IF EXISTS(SELECT 1 FROM credit.fink_booking WHERE intent_id=iid AND state='SUCCEEDED') THEN
  SELECT coalesce(loan_journal,payment_journal,iid) INTO jid FROM credit.fink_booking WHERE intent_id=iid;
  UPDATE credit.fink_funding_intent SET state='CREDIT_COMMITTED' WHERE intent_id=iid;
 ELSE jid:=credit.commit_live_funding(tok,iid,body,sig,kid);
 END IF;
 -- A fresh recovery also performs verified reconciliation without scheduling a bank POST.
 UPDATE credit.fink_funding_intent SET state='RECONCILED',lease_until=clock_timestamp(),last_error=NULL WHERE intent_id=iid;
 RETURN jid;
END $$;
REVOKE ALL ON FUNCTION credit.recover_confirmed_live_funding(uuid,uuid,boolean,timestamptz,text,text,bytea,text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION credit.recover_confirmed_live_funding(uuid,uuid,boolean,timestamptz,text,text,bytea,text) TO fink_credit_app;
