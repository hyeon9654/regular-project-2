-- Unapplied. Metadata/recovery only; no bank posting or contract principal updates.
DO $$ BEGIN
 IF current_database()<>'fink_credit_dev' OR current_user<>'fink_credit_migrator' OR inet_server_port()<>15432 OR host(inet_server_addr())<>'127.0.0.1'
 OR NOT EXISTS(SELECT 1 FROM credit_guard.environment_marker WHERE singleton AND project_code='credit-extension-dev-v1') THEN RAISE EXCEPTION 'CREDIT_DATABASE_IDENTITY_REJECTED';END IF;
END $$;
CREATE SEQUENCE credit.funding_request_number;
ALTER TABLE credit.fink_funding_intent
 ADD COLUMN request_no varchar(30) NOT NULL UNIQUE DEFAULT ('CF'||lpad(nextval('credit.funding_request_number')::text,28,'0')) CHECK(length(request_no)=30),
 ADD COLUMN lease_token uuid,ADD COLUMN lease_until timestamptz,
 ADD COLUMN attempts integer NOT NULL DEFAULT 0 CHECK(attempts BETWEEN 0 AND 3),
 ADD COLUMN reconcile_attempts integer NOT NULL DEFAULT 0 CHECK(reconcile_attempts BETWEEN 0 AND 3),
 ADD COLUMN last_error varchar(80),ADD COLUMN local_journal_id uuid UNIQUE REFERENCES credit.journal(journal_id);
CREATE TABLE credit.fink_funding_reservation(
 intent_id uuid PRIMARY KEY REFERENCES credit.fink_funding_intent(intent_id),contract_id uuid NOT NULL REFERENCES credit.loan_contract(contract_id),
 kind text NOT NULL CHECK(kind IN('DRAW','REPAY')),amount numeric NOT NULL CHECK(amount>0 AND amount=trunc(amount)),
 status text NOT NULL DEFAULT 'HELD' CHECK(status IN('HELD','CONSUMED','RELEASED')),created_at timestamptz NOT NULL DEFAULT clock_timestamp()
);
CREATE INDEX ix_funding_held ON credit.fink_funding_reservation(contract_id,kind) WHERE status='HELD';
CREATE OR REPLACE FUNCTION credit.guard_fink_funding() RETURNS trigger LANGUAGE plpgsql SET search_path=pg_catalog,credit,pg_temp AS $$
BEGIN
 IF TG_OP='INSERT' THEN IF NEW.state<>'PREPARED' OR NEW.remote_reference IS NOT NULL OR NEW.local_journal_id IS NOT NULL THEN RAISE EXCEPTION 'CREDIT_FUNDING_INITIAL_STATE_REJECTED';END IF;RETURN NEW;END IF;
 IF TG_OP='DELETE' THEN RAISE EXCEPTION 'CREDIT_FUNDING_IMMUTABLE';END IF;
 IF ROW(NEW.identity_id,NEW.contract_id,NEW.kind,NEW.request_key,NEW.amount,NEW.external_account_id,NEW.upstream_request_id,NEW.request_no)
 IS DISTINCT FROM ROW(OLD.identity_id,OLD.contract_id,OLD.kind,OLD.request_key,OLD.amount,OLD.external_account_id,OLD.upstream_request_id,OLD.request_no)
 OR (OLD.remote_reference IS NOT NULL AND NEW.remote_reference IS DISTINCT FROM OLD.remote_reference)
 OR (OLD.local_journal_id IS NOT NULL AND NEW.local_journal_id IS DISTINCT FROM OLD.local_journal_id) OR OLD.state IN('RECONCILED','REVIEW_REQUIRED')
 OR current_user<>'fink_credit_migrator'
 OR NOT(NEW.state=OLD.state OR(OLD.state='PREPARED' AND NEW.state IN('REMOTE_UNKNOWN','REMOTE_CONFIRMED','REVIEW_REQUIRED'))
 OR(OLD.state='REMOTE_UNKNOWN' AND NEW.state IN('REMOTE_CONFIRMED','REVIEW_REQUIRED')) OR(OLD.state='REMOTE_CONFIRMED' AND NEW.state IN('CREDIT_COMMITTED','REVIEW_REQUIRED'))
 OR(OLD.state='CREDIT_COMMITTED' AND NEW.state IN('RECONCILED','REVIEW_REQUIRED'))) THEN RAISE EXCEPTION 'CREDIT_FUNDING_TRANSITION_REJECTED';END IF;
 NEW.updated_at:=clock_timestamp();RETURN NEW;
END $$;
CREATE FUNCTION credit.reserve_fink_funding(actor uuid,cid uuid,k text,a numeric,account bigint,rkey text,observed timestamptz,cleared boolean,expires timestamptz)
RETURNS SETOF credit.fink_funding_intent LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
DECLARE c credit.loan_contract%ROWTYPE;r credit.fink_funding_intent%ROWTYPE;held numeric;t timestamptz;
BEGIN
 -- Stable advisory key order: request scope, contract row; every later financial executor must preserve it.
 PERFORM pg_advisory_xact_lock(hashtextextended(actor::text||':'||k||':'||rkey,0));
 SELECT * INTO c FROM credit.loan_contract WHERE contract_id=cid AND member_id=actor FOR UPDATE;
 IF NOT FOUND OR NOT EXISTS(SELECT 1 FROM credit.fink_contract_binding WHERE contract_id=cid AND identity_id=actor) THEN RAISE EXCEPTION 'CREDIT_FORBIDDEN';END IF;
 SELECT * INTO r FROM credit.fink_funding_intent WHERE identity_id=actor AND kind=k AND request_key=rkey;
 IF FOUND THEN IF r.contract_id<>cid OR r.amount IS DISTINCT FROM a OR r.external_account_id IS DISTINCT FROM account THEN RAISE EXCEPTION 'CREDIT_IDEMPOTENCY_CONFLICT';END IF;RETURN NEXT r;RETURN;END IF;
 t:=clock_timestamp();
 IF expires IS NULL OR expires<=t OR expires>t+interval '30 seconds' THEN RAISE EXCEPTION 'CREDIT_FORBIDDEN';END IF;
 IF c.status<>'ACTIVE' THEN RAISE EXCEPTION 'CREDIT_CONTRACT_NOT_ACTIVE';END IF;
 IF a IS NULL OR a<=0 OR a<>trunc(a) OR k IS NULL OR k NOT IN('DRAW','REPAY') OR rkey IS NULL OR rkey !~ '^[A-Za-z0-9._:-]{1,128}$' THEN RAISE EXCEPTION 'CREDIT_INVALID_INPUT';END IF;
 IF cleared IS DISTINCT FROM true OR observed IS NULL OR observed>t OR t-observed>=interval '60 seconds' THEN RAISE EXCEPTION 'CREDIT_ELIGIBILITY_UNKNOWN';END IF;
 IF NOT EXISTS(SELECT 1 FROM credit.fink_account_binding WHERE identity_id=actor AND external_account_id=account AND source='FINK_LIVE' AND account_state='ACTIVE') THEN RAISE EXCEPTION 'CREDIT_FORBIDDEN';END IF;
 IF k='DRAW' AND ((t AT TIME ZONE 'Asia/Seoul')::date<c.start_date OR (t AT TIME ZONE 'Asia/Seoul')::date>=c.maturity_date) THEN RAISE EXCEPTION 'CREDIT_CONTRACT_NOT_ACTIVE';END IF;
 SELECT coalesce(sum(amount),0) INTO held FROM credit.fink_funding_reservation WHERE contract_id=cid AND kind=k AND status='HELD';
 IF a+held>(CASE WHEN k='DRAW' THEN c.agreed_limit-c.used_principal ELSE c.used_principal END) THEN RAISE EXCEPTION 'CREDIT_FUNDING_CAPACITY_EXCEEDED';END IF;
 INSERT INTO credit.fink_funding_intent(identity_id,contract_id,kind,request_key,amount,external_account_id) VALUES(actor,cid,k,rkey,a,account) RETURNING * INTO r;
 INSERT INTO credit.fink_funding_reservation(intent_id,contract_id,kind,amount) VALUES(r.intent_id,cid,k,a);RETURN NEXT r;
END $$;
CREATE FUNCTION credit.claim_fink_funding(tok uuid,batch integer) RETURNS SETOF credit.fink_funding_intent LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
BEGIN
 IF tok IS NULL OR batch IS NULL OR batch NOT BETWEEN 1 AND 25 THEN RAISE EXCEPTION 'CREDIT_INVALID_INPUT';END IF;
 UPDATE credit.fink_funding_intent SET state='REVIEW_REQUIRED',last_error='RETRY_EXHAUSTED'
 WHERE state NOT IN('REVIEW_REQUIRED','RECONCILED') AND ((state<>'CREDIT_COMMITTED' AND attempts>=3) OR(state='CREDIT_COMMITTED' AND reconcile_attempts>=3)) AND lease_until<=clock_timestamp();
 RETURN QUERY UPDATE credit.fink_funding_intent f SET lease_token=tok,lease_until=clock_timestamp()+interval '30 seconds',
 attempts=CASE WHEN f.state='CREDIT_COMMITTED' THEN f.attempts ELSE f.attempts+1 END,
 reconcile_attempts=CASE WHEN f.state='CREDIT_COMMITTED' THEN f.reconcile_attempts+1 ELSE f.reconcile_attempts END
 WHERE f.intent_id IN(SELECT i.intent_id FROM credit.fink_funding_intent i WHERE i.state NOT IN('REVIEW_REQUIRED','RECONCILED')
 AND((i.state='CREDIT_COMMITTED' AND i.reconcile_attempts<3) OR(i.state<>'CREDIT_COMMITTED' AND i.attempts<3))
 AND(i.lease_until IS NULL OR i.lease_until<=clock_timestamp()) ORDER BY i.created_at,i.intent_id LIMIT batch FOR UPDATE SKIP LOCKED) RETURNING f.*;
END $$;
CREATE FUNCTION credit.record_fink_funding(tok uuid,iid uuid,next_state text,ref text,local_id uuid,reason text) RETURNS void LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
DECLARE i credit.fink_funding_intent%ROWTYPE;c credit.loan_contract%ROWTYPE;delta numeric;
BEGIN
 SELECT * INTO i FROM credit.fink_funding_intent WHERE intent_id=iid;
 IF NOT FOUND THEN RAISE EXCEPTION 'CREDIT_FUNDING_LEASE_LOST';END IF;
 SELECT * INTO c FROM credit.loan_contract WHERE contract_id=i.contract_id FOR UPDATE;
 SELECT * INTO i FROM credit.fink_funding_intent WHERE intent_id=iid FOR UPDATE;
 IF tok IS NULL OR i.lease_token IS NULL OR i.lease_until IS NULL OR i.lease_token IS DISTINCT FROM tok OR i.lease_until<=clock_timestamp() THEN RAISE EXCEPTION 'CREDIT_FUNDING_LEASE_LOST';END IF;
 IF reason IS NOT NULL AND reason !~ '^[A-Z_]{1,80}$' THEN RAISE EXCEPTION 'CREDIT_INVALID_INPUT';END IF;
 IF next_state='CREDIT_COMMITTED' THEN
  SELECT coalesce(sum(l.debit-l.credit),0) INTO delta FROM credit.journal j JOIN credit.journal_line l USING(journal_id)
   WHERE j.journal_id=local_id AND j.operation_id=i.intent_id AND j.status='POSTED' AND l.ledger_account_id=c.principal_ledger_account_id;
  IF local_id IS NULL OR delta<>(CASE WHEN i.kind='DRAW' THEN i.amount ELSE -i.amount END) THEN RAISE EXCEPTION 'CREDIT_LEDGER_INTEGRITY_FAILURE';END IF;
 END IF;
 UPDATE credit.fink_funding_intent SET state=next_state,remote_reference=coalesce(ref,remote_reference),local_journal_id=coalesce(local_id,local_journal_id),last_error=reason,
  lease_until=CASE WHEN next_state IN('REMOTE_UNKNOWN','REMOTE_CONFIRMED','CREDIT_COMMITTED') AND reason IS NULL THEN lease_until ELSE clock_timestamp() END WHERE intent_id=iid;
 IF next_state='CREDIT_COMMITTED' THEN UPDATE credit.fink_funding_reservation SET status='CONSUMED' WHERE intent_id=iid;END IF;
 -- Uncertain/confirmed remote outcomes never release capacity. Explicit remote rejection only.
 IF next_state='REVIEW_REQUIRED' AND reason='REMOTE_REJECTED' AND i.state IN('PREPARED','REMOTE_UNKNOWN') AND i.remote_reference IS NULL THEN UPDATE credit.fink_funding_reservation SET status='RELEASED' WHERE intent_id=iid;END IF;
END $$;
REVOKE ALL ON credit.fink_funding_reservation FROM PUBLIC,fink_credit_app;
GRANT SELECT ON credit.fink_funding_reservation TO fink_credit_app;
REVOKE ALL ON SEQUENCE credit.funding_request_number FROM PUBLIC,fink_credit_app;
REVOKE ALL ON FUNCTION credit.reserve_fink_funding(uuid,uuid,text,numeric,bigint,text,timestamptz,boolean,timestamptz),credit.claim_fink_funding(uuid,integer),credit.record_fink_funding(uuid,uuid,text,text,uuid,text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION credit.reserve_fink_funding(uuid,uuid,text,numeric,bigint,text,timestamptz,boolean,timestamptz),credit.claim_fink_funding(uuid,integer),credit.record_fink_funding(uuid,uuid,text,text,uuid,text) TO fink_credit_app;
