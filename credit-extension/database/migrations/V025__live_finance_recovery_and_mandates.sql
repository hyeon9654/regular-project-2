DO $$ BEGIN
 IF current_database()<>'fink_credit_dev' OR current_user<>'fink_credit_migrator' OR inet_server_port()<>15432
 OR host(inet_server_addr())<>'127.0.0.1' OR NOT EXISTS(SELECT 1 FROM credit_guard.environment_marker WHERE singleton AND project_code='credit-extension-dev-v1')
 THEN RAISE EXCEPTION 'CREDIT_DATABASE_IDENTITY_REJECTED';END IF;
END $$;
CREATE FUNCTION credit.require_live_submission(iid uuid) RETURNS void LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
DECLARE i credit.fink_funding_intent%ROWTYPE;c credit.loan_contract%ROWTYPE;p jsonb;t timestamptz:=clock_timestamp();expected jsonb;reserved jsonb;
BEGIN
 SELECT * INTO i FROM credit.fink_funding_intent WHERE intent_id=iid;
 SELECT * INTO c FROM credit.loan_contract WHERE contract_id=i.contract_id FOR UPDATE;
 SELECT payload INTO p FROM credit.fink_funding_command WHERE intent_id=iid AND auth_ready;
 IF i.state<>'REMOTE_UNKNOWN' OR p IS NULL OR c.status<>'ACTIVE' OR to_timestamp((p->>'expiresEpoch')::bigint)<=t THEN RAISE EXCEPTION 'CREDIT_FUNDING_NOT_READY';END IF;
 IF i.kind='DRAW' AND((t AT TIME ZONE 'Asia/Seoul')::date>=credit.effective_maturity(c.contract_id)
 OR EXISTS(SELECT 1 FROM credit.contract_closure WHERE contract_id=c.contract_id)
 OR EXISTS(SELECT 1 FROM credit.invoice_balance WHERE contract_id=c.contract_id AND collection_authorized AND effective_due<(t AT TIME ZONE 'Asia/Seoul')::date AND normal_unpaid+overdue_unpaid>0)) THEN RAISE EXCEPTION 'CREDIT_DRAWDOWN_RESTRICTED';END IF;
 IF i.kind='AUTO_INTEREST' THEN
  IF NOT EXISTS(SELECT 1 FROM credit.fink_debit_mandate WHERE mandate_id=(p->>'mandateId')::uuid AND contract_id=c.contract_id AND state='ACTIVE') THEN RAISE EXCEPTION 'CREDIT_MANDATE_REQUIRED';END IF;
  IF (p->>'borrowLimit')::numeric>0 AND NOT coalesce((SELECT enabled FROM credit.fink_interest_credit_consent WHERE contract_id=c.contract_id ORDER BY recorded_at DESC,consent_id DESC LIMIT 1),false) THEN RAISE EXCEPTION 'CREDIT_TERMS_CHANGED';END IF;
 END IF;
 IF i.kind IN('GENERAL_REPAY','AUTO_INTEREST') THEN
  SELECT allocations INTO reserved FROM credit.fink_funding_command WHERE intent_id=iid;
  SELECT coalesce(jsonb_agg(jsonb_build_object('invoiceId',invoice_id,'normal',normal_unpaid,'overdue',overdue_unpaid) ORDER BY effective_due,invoice_id),'[]'::jsonb)
  INTO expected FROM credit.invoice_balance WHERE contract_id=c.contract_id AND collection_authorized AND effective_due<=(t AT TIME ZONE 'Asia/Seoul')::date AND normal_unpaid+overdue_unpaid>0;
  IF expected IS DISTINCT FROM reserved THEN RAISE EXCEPTION 'CREDIT_TERMS_CHANGED';END IF;
 END IF;
END $$;
CREATE FUNCTION credit.claim_live_funding(tok uuid,batch integer) RETURNS SETOF credit.fink_funding_intent
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
BEGIN
 IF tok IS NULL OR batch IS NULL OR batch NOT BETWEEN 1 AND 25 THEN RAISE EXCEPTION 'CREDIT_INVALID_INPUT';END IF;
 UPDATE credit.fink_funding_intent f SET state='REVIEW_REQUIRED',last_error='RETRY_EXHAUSTED'
 WHERE EXISTS(SELECT 1 FROM credit.fink_funding_command c WHERE c.intent_id=f.intent_id AND c.auth_ready)
 AND f.state NOT IN('REVIEW_REQUIRED','RECONCILED') AND ((f.state<>'CREDIT_COMMITTED' AND f.attempts>=3) OR(f.state='CREDIT_COMMITTED' AND f.reconcile_attempts>=3)) AND f.lease_until<=clock_timestamp();
 RETURN QUERY UPDATE credit.fink_funding_intent f SET lease_token=tok,lease_until=clock_timestamp()+interval '30 seconds',
 attempts=CASE WHEN f.state='CREDIT_COMMITTED' THEN f.attempts ELSE f.attempts+1 END,
 reconcile_attempts=CASE WHEN f.state='CREDIT_COMMITTED' THEN f.reconcile_attempts+1 ELSE f.reconcile_attempts END
 WHERE f.intent_id IN(SELECT i.intent_id FROM credit.fink_funding_intent i JOIN credit.fink_funding_command c USING(intent_id)
 WHERE c.auth_ready AND i.state NOT IN('REVIEW_REQUIRED','RECONCILED')
 AND((i.state='CREDIT_COMMITTED' AND i.reconcile_attempts<3) OR(i.state<>'CREDIT_COMMITTED' AND i.attempts<3))
 AND(i.lease_until IS NULL OR i.lease_until<=clock_timestamp()) ORDER BY i.created_at,i.intent_id LIMIT batch FOR UPDATE OF i SKIP LOCKED) RETURNING f.*;
END $$;
CREATE FUNCTION credit.reconcile_live_funding(tok uuid,iid uuid,body text,sig bytea,kid text) RETURNS void
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
DECLARE receipt jsonb;
BEGIN
 receipt:=credit.accept_fink_bank_receipt(tok,iid,body,sig,kid);
 IF NOT EXISTS(SELECT 1 FROM credit.fink_booking b JOIN credit.fink_funding_command c USING(intent_id)
 WHERE b.intent_id=iid AND b.state='SUCCEEDED' AND receipt->>'approvalHash'=c.canonical_hash)
 OR NOT EXISTS(SELECT 1 FROM credit.fink_funding_reservation WHERE intent_id=iid AND status='CONSUMED') THEN RAISE EXCEPTION 'CREDIT_RECONCILIATION_FAILED';END IF;
 UPDATE credit.fink_funding_intent SET state='RECONCILED',lease_until=clock_timestamp(),last_error=NULL WHERE intent_id=iid AND state='CREDIT_COMMITTED';
 IF NOT FOUND THEN RAISE EXCEPTION 'CREDIT_RECONCILIATION_FAILED';END IF;
END $$;
CREATE FUNCTION credit.prepare_live_mandate(actor uuid,cid uuid,mid uuid,ceiling numeric,s jsonb,expires timestamptz)
RETURNS SETOF credit.fink_debit_mandate LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
DECLARE c credit.loan_contract%ROWTYPE;a credit.fink_bank_account%ROWTYPE;r credit.fink_debit_mandate%ROWTYPE;cv uuid;credential uuid;p jsonb;body text;field text;key record;t timestamptz;
BEGIN
 SELECT * INTO c FROM credit.loan_contract WHERE contract_id=cid AND member_id=actor FOR UPDATE;
 SELECT * INTO a FROM credit.fink_bank_account WHERE contract_id=cid;
 IF c.contract_id IS NULL OR a.contract_id IS NULL THEN RAISE EXCEPTION 'CREDIT_FORBIDDEN';END IF;
 SELECT * INTO r FROM credit.fink_debit_mandate WHERE mandate_id=mid;
 IF FOUND THEN
  IF r.contract_id<>cid OR r.identity_id<>actor OR(r.payload->>'ceiling')::numeric IS DISTINCT FROM ceiling THEN RAISE EXCEPTION 'CREDIT_IDEMPOTENCY_CONFLICT';END IF;RETURN NEXT r;RETURN;
 END IF;
 PERFORM credit.require_live_snapshot(actor,a.external_account_id,s,false);t:=clock_timestamp();
 IF c.status<>'ACTIVE' OR ceiling IS NULL OR ceiling<=0 OR ceiling<>trunc(ceiling) OR mid IS NULL
 OR (t AT TIME ZONE 'Asia/Seoul')::date>=credit.effective_maturity(cid) OR EXISTS(SELECT 1 FROM credit.contract_closure WHERE contract_id=cid)
 THEN RAISE EXCEPTION 'CREDIT_MANDATE_REQUIRED';END IF;
 IF expires IS NULL OR expires<=t OR expires>t+interval '30 seconds' THEN RAISE EXCEPTION 'CREDIT_FORBIDDEN';END IF;
 SELECT (r0->>'credentialVersion')::uuid INTO credential FROM jsonb_array_elements(s->'accounts') r0 WHERE (r0->>'accountId')::bigint=a.external_account_id;
 cv:=credit.live_conditions_version(cid);
 IF credential IS NULL OR cv IS NULL THEN RAISE EXCEPTION 'CREDIT_PLATFORM_STATE_UNKNOWN';END IF;
 SELECT key_id,secret INTO key FROM credit_funding_guard.approval_key WHERE enabled ORDER BY key_id LIMIT 1;
 IF key.secret IS NULL THEN RAISE EXCEPTION 'CREDIT_FUNDING_NOT_CONFIGURED';END IF;
 p:=jsonb_build_object('mandateId',mid::text,'contractId',cid::text,'partyId',actor::text,'memberId',credit.fink_customer_subject(actor)::text,'accountId',a.external_account_id::text,'credentialVersion',credential::text,
 'contractStartEpoch',floor(extract(epoch FROM c.start_date::timestamp AT TIME ZONE 'Asia/Seoul'))::bigint::text,
 'contractEndEpoch',floor(extract(epoch FROM credit.effective_maturity(cid)::timestamp AT TIME ZONE 'Asia/Seoul'))::bigint::text,
 'startsEpoch',floor(extract(epoch FROM t))::bigint::text,'endsEpoch',floor(extract(epoch FROM credit.effective_maturity(cid)::timestamp AT TIME ZONE 'Asia/Seoul'))::bigint::text,
 'ceiling',trunc(ceiling)::text,'conditionsVersion',cv::text);
 body:='FINK-INTEREST-MANDATE-V1';
 FOREACH field IN ARRAY ARRAY['mandateId','contractId','partyId','memberId','accountId','credentialVersion','contractStartEpoch','contractEndEpoch','startsEpoch','endsEpoch','ceiling','conditionsVersion'] LOOP body:=body||'|'||(p->>field);END LOOP;
 INSERT INTO credit.fink_debit_mandate(mandate_id,contract_id,identity_id,payload,signature,key_id) VALUES(mid,cid,actor,p,public.hmac(convert_to(body,'UTF8'),key.secret,'sha256'),key.key_id) RETURNING * INTO r;RETURN NEXT r;
END $$;
CREATE FUNCTION credit.live_mandate_status(actor uuid,cid uuid,mid uuid,next_state text) RETURNS void
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
BEGIN
 PERFORM contract_id FROM credit.loan_contract WHERE contract_id=cid AND member_id=actor FOR UPDATE;
 IF NOT FOUND OR next_state NOT IN('ACTIVE','REVOKED') THEN RAISE EXCEPTION 'CREDIT_FORBIDDEN';END IF;
 UPDATE credit.fink_debit_mandate SET state=next_state,revoked_at=CASE WHEN next_state='REVOKED' THEN clock_timestamp() END
 WHERE mandate_id=mid AND contract_id=cid AND identity_id=actor AND(state='PENDING' OR(state='ACTIVE' AND next_state='REVOKED'));
 IF NOT FOUND AND NOT EXISTS(SELECT 1 FROM credit.fink_debit_mandate WHERE mandate_id=mid AND contract_id=cid AND identity_id=actor AND state=next_state) THEN RAISE EXCEPTION 'CREDIT_MANDATE_REVOKED';END IF;
END $$;
CREATE FUNCTION credit.live_mandate_revocation(actor uuid,cid uuid,mid uuid) RETURNS jsonb
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
DECLARE key record;
BEGIN
 PERFORM credit.live_mandate_status(actor,cid,mid,'REVOKED');
 SELECT key_id,secret INTO key FROM credit_funding_guard.approval_key WHERE enabled ORDER BY key_id LIMIT 1;
 IF key.secret IS NULL THEN RAISE EXCEPTION 'CREDIT_FUNDING_NOT_CONFIGURED';END IF;
 RETURN jsonb_build_object('mandateId',mid,'signatureBase64',encode(public.hmac(convert_to('FINK-REVOKE-V1|'||mid::text,'UTF8'),key.secret,'sha256'),'base64'),'keyId',key.key_id);
END $$;
CREATE FUNCTION credit.live_borrow_consent(actor uuid,cid uuid,enabled boolean,expires timestamptz) RETURNS void
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
BEGIN
 PERFORM contract_id FROM credit.loan_contract WHERE contract_id=cid AND member_id=actor AND status='ACTIVE' FOR UPDATE;
 IF NOT FOUND OR enabled IS NULL OR expires IS NULL OR expires<=clock_timestamp() OR expires>clock_timestamp()+interval '30 seconds' THEN RAISE EXCEPTION 'CREDIT_FORBIDDEN';END IF;
 INSERT INTO credit.fink_interest_credit_consent(contract_id,identity_id,policy_version,enabled) VALUES(cid,actor,'INTEREST_CREDIT_V1',enabled);
END $$;
-- An unresolved remote payment must finish before historical closing/billing can become immutable.
CREATE FUNCTION credit.live_finance_barrier(cid uuid) RETURNS void LANGUAGE plpgsql SET search_path=pg_catalog,credit,pg_temp AS $$
BEGIN
 IF EXISTS(SELECT 1 FROM credit.fink_funding_reservation WHERE contract_id=cid AND status='HELD') THEN RAISE EXCEPTION 'CREDIT_PAYMENT_PENDING';END IF;
END $$;
ALTER FUNCTION credit.record_daily_interest(uuid,date,numeric) RENAME TO record_daily_interest_before_live;
CREATE FUNCTION credit.record_daily_interest(cid uuid,d date,java_amount numeric) RETURNS SETOF credit.daily_interest
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
BEGIN
 PERFORM contract_id FROM credit.loan_contract WHERE contract_id=cid FOR UPDATE;
 IF EXISTS(SELECT 1 FROM credit.fink_bank_account WHERE contract_id=cid) AND NOT EXISTS(SELECT 1 FROM credit.daily_interest WHERE contract_id=cid AND business_date=d) THEN PERFORM credit.live_finance_barrier(cid);END IF;
 RETURN QUERY SELECT * FROM credit.record_daily_interest_before_live(cid,d,java_amount);
END $$;
ALTER FUNCTION credit.finalize_interest_invoice(uuid,date) RENAME TO finalize_interest_invoice_before_live;
CREATE FUNCTION credit.finalize_interest_invoice(cid uuid,d date) RETURNS SETOF credit.interest_invoice
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
BEGIN
 PERFORM contract_id FROM credit.loan_contract WHERE contract_id=cid FOR UPDATE;
 IF EXISTS(SELECT 1 FROM credit.fink_bank_account WHERE contract_id=cid) AND NOT EXISTS(SELECT 1 FROM credit.interest_invoice WHERE contract_id=cid AND due_date=d) THEN PERFORM credit.live_finance_barrier(cid);END IF;
 RETURN QUERY SELECT * FROM credit.finalize_interest_invoice_before_live(cid,d);
END $$;
CREATE FUNCTION credit.guard_live_account_definition() RETURNS trigger LANGUAGE plpgsql SET search_path=pg_catalog,credit,pg_temp AS $$
BEGIN
 IF EXISTS(SELECT 1 FROM credit.fink_bank_account WHERE clearing_account=OLD.ledger_account_id) THEN
  IF TG_OP='DELETE' THEN RAISE EXCEPTION 'CREDIT_CONTRACT_ACCOUNT_IMMUTABLE';END IF;
  IF to_jsonb(OLD) IS DISTINCT FROM to_jsonb(NEW) THEN RAISE EXCEPTION 'CREDIT_CONTRACT_ACCOUNT_IMMUTABLE';END IF;
 END IF;
 IF TG_OP='DELETE' THEN RETURN OLD;ELSE RETURN NEW;END IF;
END $$;
CREATE TRIGGER tr_live_account_definition BEFORE UPDATE OR DELETE ON credit.ledger_account FOR EACH ROW EXECUTE FUNCTION credit.guard_live_account_definition();
CREATE FUNCTION credit.guard_live_invoice_review() RETURNS trigger LANGUAGE plpgsql SET search_path=pg_catalog,credit,pg_temp AS $$
DECLARE cid uuid;
BEGIN
 SELECT contract_id INTO cid FROM credit.interest_invoice WHERE invoice_id=NEW.invoice_id;
 IF EXISTS(SELECT 1 FROM credit.fink_bank_account WHERE contract_id=cid) THEN
  PERFORM contract_id FROM credit.loan_contract WHERE contract_id=cid FOR UPDATE;
  PERFORM credit.live_finance_barrier(cid);
 END IF;RETURN NEW;
END $$;
CREATE TRIGGER tr_live_invoice_review BEFORE INSERT ON credit.invoice_review FOR EACH ROW EXECUTE FUNCTION credit.guard_live_invoice_review();
CREATE FUNCTION credit.check_live_booking() RETURNS trigger LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
DECLARE b credit.fink_booking%ROWTYPE;i credit.fink_funding_intent%ROWTYPE;c credit.loan_contract%ROWTYPE;clearing uuid;j uuid;delta numeric;
BEGIN
 SELECT * INTO b FROM credit.fink_booking WHERE intent_id=NEW.intent_id;SELECT * INTO i FROM credit.fink_funding_intent WHERE intent_id=NEW.intent_id;
 SELECT * INTO c FROM credit.loan_contract WHERE contract_id=b.contract_id;SELECT clearing_account INTO clearing FROM credit.fink_bank_account WHERE contract_id=b.contract_id;
 IF b.state<>'SUCCEEDED' OR i.state NOT IN('CREDIT_COMMITTED','RECONCILED') OR NOT EXISTS(SELECT 1 FROM credit.fink_bank_receipt WHERE intent_id=b.intent_id)
 OR NOT EXISTS(SELECT 1 FROM credit.fink_funding_reservation WHERE intent_id=b.intent_id AND status='CONSUMED')
 OR (b.borrowed=0)<>(b.loan_journal IS NULL) OR (b.normal_paid+b.overdue_paid+b.principal_paid=0)<>(b.payment_journal IS NULL)
 OR b.normal_paid<>coalesce((SELECT sum(normal_paid) FROM credit.fink_invoice_allocation WHERE intent_id=b.intent_id),0)
 OR b.overdue_paid<>coalesce((SELECT sum(overdue_paid) FROM credit.fink_invoice_allocation WHERE intent_id=b.intent_id),0)
 THEN RAISE EXCEPTION 'CREDIT_LEDGER_INTEGRITY_FAILURE';END IF;
 FOREACH j IN ARRAY ARRAY[b.loan_journal,b.payment_journal] LOOP
  IF j IS NOT NULL AND NOT EXISTS(SELECT 1 FROM credit.journal WHERE journal_id=j AND operation_id=b.intent_id AND status='POSTED') THEN RAISE EXCEPTION 'CREDIT_LEDGER_INTEGRITY_FAILURE';END IF;
 END LOOP;
 SELECT coalesce(sum(l.debit-l.credit),0) INTO delta FROM credit.journal_line l WHERE l.journal_id IN(b.loan_journal,b.payment_journal) AND l.ledger_account_id=c.principal_ledger_account_id;
 IF delta<>b.borrowed-b.principal_paid THEN RAISE EXCEPTION 'CREDIT_LEDGER_INTEGRITY_FAILURE';END IF;
 RETURN NULL;
END $$;
CREATE CONSTRAINT TRIGGER ct_live_booking AFTER INSERT OR UPDATE ON credit.fink_booking DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION credit.check_live_booking();
REVOKE ALL ON FUNCTION credit.record_daily_interest_before_live(uuid,date,numeric),credit.finalize_interest_invoice_before_live(uuid,date),credit.live_finance_barrier(uuid),credit.guard_live_account_definition(),credit.check_live_booking() FROM PUBLIC,fink_credit_app;
REVOKE ALL ON FUNCTION credit.guard_live_invoice_review() FROM PUBLIC,fink_credit_app;
REVOKE ALL ON FUNCTION credit.require_live_submission(uuid) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION credit.require_live_submission(uuid) TO fink_credit_app;
REVOKE ALL ON FUNCTION credit.claim_live_funding(uuid,integer),credit.reconcile_live_funding(uuid,uuid,text,bytea,text),credit.prepare_live_mandate(uuid,uuid,uuid,numeric,jsonb,timestamptz),credit.live_mandate_status(uuid,uuid,uuid,text),credit.live_mandate_revocation(uuid,uuid,uuid),credit.live_borrow_consent(uuid,uuid,boolean,timestamptz),credit.record_daily_interest(uuid,date,numeric),credit.finalize_interest_invoice(uuid,date) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION credit.claim_live_funding(uuid,integer),credit.reconcile_live_funding(uuid,uuid,text,bytea,text),credit.prepare_live_mandate(uuid,uuid,uuid,numeric,jsonb,timestamptz),credit.live_mandate_status(uuid,uuid,uuid,text),credit.live_mandate_revocation(uuid,uuid,uuid),credit.live_borrow_consent(uuid,uuid,boolean,timestamptz),credit.record_daily_interest(uuid,date,numeric),credit.finalize_interest_invoice(uuid,date) TO fink_credit_app;
