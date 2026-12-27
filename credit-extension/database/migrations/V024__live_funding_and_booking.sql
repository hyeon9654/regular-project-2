-- New code only. Apply to an owned temporary cluster until development application is approved.
DO $$ BEGIN
 IF current_database()<>'fink_credit_dev' OR current_user<>'fink_credit_migrator' OR inet_server_port()<>15432
 OR host(inet_server_addr())<>'127.0.0.1' OR NOT EXISTS(SELECT 1 FROM credit_guard.environment_marker WHERE singleton AND project_code='credit-extension-dev-v1')
 THEN RAISE EXCEPTION 'CREDIT_DATABASE_IDENTITY_REJECTED';END IF;
END $$;
CREATE TABLE credit_funding_guard.approval_key(key_id text PRIMARY KEY,secret bytea NOT NULL CHECK(octet_length(secret)>=32),enabled boolean NOT NULL DEFAULT true);
REVOKE ALL ON credit_funding_guard.approval_key FROM PUBLIC,fink_credit_app;
ALTER TABLE credit.fink_contract_binding DROP CONSTRAINT fink_contract_binding_dates_provisional_check;
ALTER TABLE credit.fink_funding_intent DROP CONSTRAINT fink_funding_intent_kind_check;
ALTER TABLE credit.fink_funding_intent ADD CHECK(kind IN('DRAW','REPAY','GENERAL_REPAY','AUTO_INTEREST'));
ALTER TABLE credit.fink_funding_reservation DROP CONSTRAINT fink_funding_reservation_kind_check;
ALTER TABLE credit.fink_funding_reservation ADD CHECK(kind IN('DRAW','REPAY','GENERAL_REPAY','AUTO_INTEREST'));
ALTER TABLE credit.fink_funding_reservation DROP CONSTRAINT fink_funding_reservation_amount_check;
ALTER TABLE credit.fink_funding_reservation ADD CHECK(amount=trunc(amount) AND amount>=0 AND(kind='AUTO_INTEREST' OR amount>0));
CREATE TABLE credit.fink_activation(
 contract_id uuid PRIMARY KEY REFERENCES credit.loan_contract,application_id uuid NOT NULL UNIQUE REFERENCES credit.fink_consent,
 challenge_id uuid NOT NULL UNIQUE REFERENCES credit.fink_otp,contact_version text NOT NULL,activated_at timestamptz NOT NULL DEFAULT clock_timestamp()
);
CREATE TABLE credit.fink_bank_account(
 contract_id uuid PRIMARY KEY REFERENCES credit.loan_contract,external_account_id bigint NOT NULL,
 clearing_account uuid NOT NULL UNIQUE REFERENCES credit.ledger_account,credential_version uuid NOT NULL
);
CREATE TABLE credit.fink_debit_mandate(
 mandate_id uuid PRIMARY KEY,contract_id uuid NOT NULL REFERENCES credit.loan_contract,identity_id uuid NOT NULL REFERENCES credit.fink_party,
 payload jsonb NOT NULL,signature bytea NOT NULL,key_id text NOT NULL,
 state text NOT NULL DEFAULT 'PENDING' CHECK(state IN('PENDING','ACTIVE','REVOKED')),
 created_at timestamptz NOT NULL DEFAULT clock_timestamp(),revoked_at timestamptz
);
CREATE TABLE credit.fink_interest_credit_consent(
 consent_id uuid PRIMARY KEY DEFAULT gen_random_uuid(),contract_id uuid NOT NULL REFERENCES credit.loan_contract,
 identity_id uuid NOT NULL REFERENCES credit.fink_party,policy_version text NOT NULL CHECK(policy_version='INTEREST_CREDIT_V1'),
 enabled boolean NOT NULL,recorded_at timestamptz NOT NULL DEFAULT clock_timestamp()
);
CREATE TABLE credit.fink_funding_command(
 intent_id uuid PRIMARY KEY REFERENCES credit.fink_funding_intent,payload jsonb NOT NULL,canonical_hash text NOT NULL,
 signature bytea NOT NULL,key_id text NOT NULL,allocations jsonb NOT NULL CHECK(jsonb_typeof(allocations)='array'),
 auth_ready boolean NOT NULL DEFAULT false,created_at timestamptz NOT NULL DEFAULT clock_timestamp()
);
CREATE TABLE credit.fink_booking(
 intent_id uuid PRIMARY KEY REFERENCES credit.fink_funding_intent,contract_id uuid NOT NULL REFERENCES credit.loan_contract,
 transaction_id xid8 NOT NULL DEFAULT pg_current_xact_id(),lease_token uuid NOT NULL,
 principal_before numeric NOT NULL,principal_after numeric NOT NULL,normal_paid numeric NOT NULL,overdue_paid numeric NOT NULL,principal_paid numeric NOT NULL,borrowed numeric NOT NULL,
 loan_journal uuid UNIQUE REFERENCES credit.journal DEFERRABLE INITIALLY DEFERRED,payment_journal uuid UNIQUE REFERENCES credit.journal DEFERRABLE INITIALLY DEFERRED,
 state text NOT NULL CHECK(state IN('APPLYING','SUCCEEDED')),booked_at timestamptz NOT NULL DEFAULT clock_timestamp(),
 CHECK(least(principal_before,principal_after,normal_paid,overdue_paid,principal_paid,borrowed)>=0),CHECK(principal_after=principal_before+borrowed-principal_paid)
);
CREATE TABLE credit.fink_invoice_allocation(
 intent_id uuid NOT NULL REFERENCES credit.fink_booking,invoice_id uuid NOT NULL REFERENCES credit.interest_invoice,
 normal_paid numeric NOT NULL CHECK(normal_paid>=0 AND normal_paid=trunc(normal_paid)),overdue_paid numeric NOT NULL CHECK(overdue_paid>=0 AND overdue_paid=trunc(overdue_paid)),
 PRIMARY KEY(intent_id,invoice_id),CHECK(normal_paid+overdue_paid>0)
);
CREATE TABLE credit_funding_guard.contract_write(
 contract_id uuid NOT NULL,transaction_id xid8 NOT NULL DEFAULT pg_current_xact_id(),
 before_state jsonb NOT NULL,after_state jsonb NOT NULL,PRIMARY KEY(contract_id,transaction_id)
);
REVOKE ALL ON credit_funding_guard.contract_write FROM PUBLIC,fink_credit_app;
CREATE FUNCTION credit.live_write_allowed(old_row jsonb,new_row jsonb) RETURNS boolean
LANGUAGE sql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
 SELECT EXISTS(SELECT 1 FROM credit_funding_guard.contract_write w WHERE w.contract_id=(old_row->>'contract_id')::uuid
 AND w.transaction_id=pg_current_xact_id() AND w.before_state=old_row AND w.after_state=new_row)
$$;
REVOKE ALL ON FUNCTION credit.live_write_allowed(jsonb,jsonb) FROM PUBLIC,fink_credit_app;

CREATE OR REPLACE VIEW credit.invoice_balance AS
 SELECT i.invoice_id,i.contract_id,i.due_date,i.period_start,i.period_end,i.normal_accrued,i.overdue_accrued,
 i.normal_carry_in,i.overdue_carry_in,i.normal_due,i.overdue_due,i.normal_carry_out,i.overdue_carry_out,i.collection_state,i.finalized_at,
 coalesce(r.revised_due,i.due_date) AS effective_due,
 (i.collection_state='READY' OR r.invoice_id IS NOT NULL) AS collection_authorized,
 i.normal_due-coalesce((SELECT sum(a.normal_paid) FROM credit.invoice_allocation a WHERE a.invoice_id=i.invoice_id),0)
 -coalesce((SELECT sum(a.normal_paid) FROM credit.fink_invoice_allocation a WHERE a.invoice_id=i.invoice_id),0) AS normal_unpaid,
 i.overdue_due-coalesce((SELECT sum(a.overdue_paid) FROM credit.invoice_allocation a WHERE a.invoice_id=i.invoice_id),0)
 -coalesce((SELECT sum(a.overdue_paid) FROM credit.fink_invoice_allocation a WHERE a.invoice_id=i.invoice_id),0) AS overdue_unpaid
 FROM credit.interest_invoice i LEFT JOIN credit.invoice_review r USING(invoice_id);

CREATE FUNCTION credit.fink_canonical(p jsonb) RETURNS text LANGUAGE plpgsql IMMUTABLE SET search_path=pg_catalog,credit,pg_temp AS $$
DECLARE fields text[]:=ARRAY['operationId','contractId','partyId','memberId','accountId','requestNo','kind','amount','overdue','normal','principal','borrowLimit','expiresEpoch','conditionsVersion','reservationVersion','observedEpoch','mandateId'];k text;b text:='FINK-FUNDING-V1';
BEGIN FOREACH k IN ARRAY fields LOOP
 IF p->>k IS NULL OR p->>k ~ '[|\r\n]' OR length(p->>k)>128 THEN RAISE EXCEPTION 'CREDIT_INVALID_INPUT';END IF;
 b:=b||'|'||(p->>k);END LOOP;RETURN b;END $$;
CREATE FUNCTION credit.live_conditions_version(cid uuid) RETURNS uuid LANGUAGE sql STABLE SET search_path=pg_catalog,credit,pg_temp AS $$
 SELECT coalesce((SELECT conditions_version FROM credit.contract_extension WHERE contract_id=cid AND status='APPLIED' ORDER BY applied_at DESC,extension_id DESC LIMIT 1),
 (SELECT a.conditions_version FROM credit.loan_application a JOIN credit.fink_application_binding b USING(application_id) WHERE b.pending_contract_id=cid))
$$;

CREATE FUNCTION credit.require_live_snapshot(actor uuid,account bigint,s jsonb,draw boolean) RETURNS timestamptz
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
DECLARE observed timestamptz;selected jsonb;n integer;
BEGIN
 IF s->>'source' IS DISTINCT FROM 'FINK_LIVE' OR s->>'memberVerified' IS DISTINCT FROM 'true'
 OR NOT EXISTS(SELECT 1 FROM credit.fink_identity WHERE identity_id=actor AND kind='CUSTOMER' AND subject=(s->>'memberSubject')::bigint)
 THEN RAISE EXCEPTION 'CREDIT_FORBIDDEN';END IF;
 observed:=(s->>'observedAt')::timestamptz;
 IF observed IS NULL OR observed>clock_timestamp() OR clock_timestamp()-observed>=interval '60 seconds' THEN RAISE EXCEPTION 'CREDIT_ELIGIBILITY_EXPIRED';END IF;
 SELECT count(*),jsonb_agg(a)->0 INTO n,selected FROM jsonb_array_elements(s->'accounts') a WHERE (a->>'accountId')::bigint=account;
 IF n<>1 OR selected->>'accountState' IS DISTINCT FROM 'ACTIVE' OR selected->>'frozen' IS DISTINCT FROM 'CLEAR'
 OR s->>'fds' IS NULL OR s->>'fds' NOT IN('CLEAR','RESTRICTED') OR s->>'explanation' IS NULL OR s->>'explanation' NOT IN('CLEAR','RESTRICTED')
 THEN RAISE EXCEPTION 'CREDIT_PLATFORM_STATE_UNKNOWN';END IF;
 IF draw AND(s->>'fds'<>'CLEAR' OR s->>'explanation'<>'CLEAR') THEN RAISE EXCEPTION 'CREDIT_PLATFORM_RESTRICTED';END IF;
 RETURN observed;
END $$;
CREATE FUNCTION credit.activate_live_contract(actor uuid,cid uuid,challenge uuid,cv uuid,s jsonb,expires timestamptz)
RETURNS SETOF credit.loan_contract LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
DECLARE c credit.loan_contract%ROWTYPE;a credit.loan_application%ROWTYPE;b credit.fink_application_binding%ROWTYPE;o credit.fink_otp%ROWTYPE;
 consent credit.fink_consent%ROWTYPE;expected jsonb;t timestamptz;d date;credential uuid;clearing uuid:=gen_random_uuid();
BEGIN
 PERFORM party_id FROM credit.party WHERE party_id=actor AND source='FINK' AND kind='CUSTOMER' FOR UPDATE;
 SELECT * INTO c FROM credit.loan_contract WHERE contract_id=cid AND member_id=actor FOR UPDATE;
 SELECT * INTO b FROM credit.fink_application_binding WHERE pending_contract_id=cid AND identity_id=actor;
 IF c.contract_id IS NULL OR b.application_id IS NULL THEN RAISE EXCEPTION 'CREDIT_FORBIDDEN';END IF;
 SELECT * INTO a FROM credit.loan_application WHERE application_id=b.application_id FOR UPDATE;
 SELECT * INTO o FROM credit.fink_otp WHERE challenge_id=challenge AND application_id=a.application_id AND identity_id=actor FOR UPDATE;
 IF c.status='ACTIVE' AND EXISTS(SELECT 1 FROM credit.fink_activation WHERE contract_id=cid AND challenge_id=challenge AND contact_version=o.contact_version)
 AND a.conditions_version=cv THEN RETURN NEXT c;RETURN;END IF;
 SELECT * INTO consent FROM credit.fink_consent WHERE application_id=a.application_id AND identity_id=actor;
 IF c.status<>'AGREEMENT_PENDING' OR a.status<>'AGREED' OR consent.conditions_version IS DISTINCT FROM cv OR a.conditions_version IS DISTINCT FROM cv
 OR consent.approved_limit IS DISTINCT FROM c.agreed_limit OR consent.approved_rate IS DISTINCT FROM c.annual_rate OR consent.payment_day IS DISTINCT FROM c.payment_day
 OR NOT EXISTS(SELECT 1 FROM credit.application_review WHERE application_id=a.application_id AND decision='APPROVED')
 THEN RAISE EXCEPTION 'CREDIT_TERMS_CHANGED';END IF;
 PERFORM credit.require_live_snapshot(actor,b.external_account_id,s,true);
 IF s->>'contactVersion' IS NULL OR s->>'contactVersion' !~ '^[a-f0-9]{64}$' OR o.contact_version IS DISTINCT FROM s->>'contactVersion'
 OR o.challenge_id IS NULL OR o.verified_at IS NULL OR o.consumed_at IS NOT NULL OR o.delivery_state<>'SENT' OR o.failures>=5
 OR o.conditions_version IS DISTINCT FROM cv OR o.terms_version IS DISTINCT FROM consent.terms_version
 OR challenge IS DISTINCT FROM(SELECT challenge_id FROM credit.fink_otp WHERE application_id=a.application_id ORDER BY issued_at DESC,challenge_id DESC LIMIT 1)
 THEN RAISE EXCEPTION 'CREDIT_OTP_REQUIRED';END IF;
 SELECT (r->>'credentialVersion')::uuid INTO credential FROM jsonb_array_elements(s->'accounts') r WHERE (r->>'accountId')::bigint=b.external_account_id;
 IF credential IS NULL OR NOT EXISTS(SELECT 1 FROM credit_funding_guard.approval_key WHERE enabled)
 OR NOT EXISTS(SELECT 1 FROM credit_funding_guard.bank_result_key) THEN RAISE EXCEPTION 'CREDIT_FUNDING_NOT_CONFIGURED';END IF;
 t:=clock_timestamp();d:=(t AT TIME ZONE 'Asia/Seoul')::date;
 IF expires IS NULL OR expires<=t OR expires>t+interval '30 seconds' THEN RAISE EXCEPTION 'CREDIT_FORBIDDEN';END IF;
 IF o.expires_at<=t THEN RAISE EXCEPTION 'CREDIT_OTP_EXPIRED';END IF;
 IF EXISTS(SELECT 1 FROM credit.loan_contract WHERE member_id=actor AND contract_id<>cid AND status<>'CLOSED') THEN RAISE EXCEPTION 'CREDIT_ACTIVE_CONTRACT_EXISTS';END IF;
 expected:=to_jsonb(c)||jsonb_build_object('status','ACTIVE','start_date',d,'maturity_date',(d+interval '1 year')::date,'version',c.version+1,'updated_at',t);
 INSERT INTO credit_funding_guard.contract_write(contract_id,before_state,after_state) VALUES(cid,to_jsonb(c),expected);
 INSERT INTO credit.ledger_account(ledger_account_id,code,account_class,normal_side) VALUES(clearing,'FINK-BANK-CLEARING-'||cid,'LIABILITY','CREDIT');
 INSERT INTO credit.fink_bank_account VALUES(cid,b.external_account_id,clearing,credential);
 INSERT INTO credit.fink_activation(contract_id,application_id,challenge_id,contact_version,activated_at) VALUES(cid,a.application_id,challenge,o.contact_version,t);
 UPDATE credit.fink_otp SET consumed_at=t WHERE challenge_id=challenge;
 UPDATE credit.loan_contract SET status='ACTIVE',start_date=d,maturity_date=(d+interval '1 year')::date,version=version+1,updated_at=t WHERE contract_id=cid RETURNING * INTO c;
 UPDATE credit.fink_contract_binding SET dates_provisional=false WHERE contract_id=cid;
 UPDATE credit.loan_application SET status='ACTIVATED',contract_id=cid,updated_at=t WHERE application_id=a.application_id;
 INSERT INTO credit.finance_enrollment(contract_id) VALUES(cid);
 INSERT INTO credit.contract_rate_history(contract_id,effective_date,annual_rate,source,reason) VALUES(cid,d,c.annual_rate,'LEGACY_TOTAL','Genuine live activation') ON CONFLICT DO NOTHING;
 RETURN NEXT c;
END $$;

CREATE FUNCTION credit.prepare_live_funding(actor uuid,cid uuid,k text,a numeric,rkey text,s jsonb,expires timestamptz)
RETURNS SETOF credit.fink_funding_intent LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
DECLARE c credit.loan_contract%ROWTYPE;i credit.fink_funding_intent%ROWTYPE;bank credit.fink_bank_account%ROWTYPE;
 normal numeric;overdue numeric;principal numeric:=0;cap numeric:=0;held numeric;observed timestamptz;t timestamptz;alloc jsonb;payload jsonb;canonical text;key record;conditions uuid;mid uuid;
BEGIN
 IF k IS NULL OR k NOT IN('DRAW','GENERAL_REPAY','AUTO_INTEREST') OR rkey IS NULL OR rkey !~ '^[A-Za-z0-9._:-]{1,128}$' THEN RAISE EXCEPTION 'CREDIT_INVALID_INPUT';END IF;
 PERFORM pg_advisory_xact_lock(hashtextextended(actor::text||':'||k||':'||rkey,0));
 SELECT * INTO c FROM credit.loan_contract WHERE contract_id=cid AND member_id=actor FOR UPDATE;
 SELECT * INTO bank FROM credit.fink_bank_account WHERE contract_id=cid;
 IF c.contract_id IS NULL OR bank.contract_id IS NULL THEN RAISE EXCEPTION 'CREDIT_FORBIDDEN';END IF;
 SELECT * INTO i FROM credit.fink_funding_intent WHERE identity_id=actor AND kind=k AND request_key=rkey;
 IF FOUND THEN
  IF i.contract_id<>cid OR(k<>'AUTO_INTEREST' AND i.amount IS DISTINCT FROM a) THEN RAISE EXCEPTION 'CREDIT_IDEMPOTENCY_CONFLICT';END IF;
  RETURN NEXT i;RETURN;
 END IF;
 t:=clock_timestamp();
 IF expires IS NULL OR expires<=t OR expires>t+interval '30 seconds' THEN RAISE EXCEPTION 'CREDIT_FORBIDDEN';END IF;
 IF c.status<>'ACTIVE' THEN RAISE EXCEPTION 'CREDIT_CONTRACT_NOT_ACTIVE';END IF;
 observed:=credit.require_live_snapshot(actor,bank.external_account_id,s,k='DRAW');
 PERFORM credit.require_finance_ready(cid);
 IF EXISTS(SELECT 1 FROM credit.fink_funding_reservation r WHERE r.contract_id=cid AND r.status='HELD' AND r.kind<>'DRAW') THEN RAISE EXCEPTION 'CREDIT_PAYMENT_PENDING';END IF;
 IF k<>'DRAW' AND EXISTS(SELECT 1 FROM credit.fink_funding_reservation r WHERE r.contract_id=cid AND r.status='HELD') THEN RAISE EXCEPTION 'CREDIT_PAYMENT_PENDING';END IF;
 IF EXISTS(SELECT 1 FROM credit.invoice_balance WHERE contract_id=cid AND normal_unpaid+overdue_unpaid>0 AND NOT collection_authorized) THEN RAISE EXCEPTION 'CREDIT_BILLING_BLOCKED';END IF;
 SELECT coalesce(sum(normal_unpaid),0),coalesce(sum(overdue_unpaid),0),coalesce(jsonb_agg(jsonb_build_object('invoiceId',invoice_id,'normal',normal_unpaid,'overdue',overdue_unpaid) ORDER BY effective_due,invoice_id),'[]'::jsonb)
 INTO normal,overdue,alloc FROM credit.invoice_balance WHERE contract_id=cid AND collection_authorized AND effective_due<=(t AT TIME ZONE 'Asia/Seoul')::date AND normal_unpaid+overdue_unpaid>0;
 SELECT coalesce(sum(r.amount),0) INTO held FROM credit.fink_funding_reservation r WHERE r.contract_id=cid AND r.status='HELD' AND r.kind IN('DRAW','AUTO_INTEREST');
 IF k='DRAW' THEN
  IF (t AT TIME ZONE 'Asia/Seoul')::date<c.start_date OR (t AT TIME ZONE 'Asia/Seoul')::date>=credit.effective_maturity(cid)
  OR EXISTS(SELECT 1 FROM credit.invoice_balance WHERE contract_id=cid AND collection_authorized AND effective_due<(t AT TIME ZONE 'Asia/Seoul')::date AND normal_unpaid+overdue_unpaid>0)
  OR EXISTS(SELECT 1 FROM credit.contract_closure WHERE contract_id=cid) THEN RAISE EXCEPTION 'CREDIT_DRAWDOWN_RESTRICTED';END IF;
  IF a IS NULL OR a<=0 OR a<>trunc(a) OR a>c.agreed_limit-c.used_principal-held THEN RAISE EXCEPTION 'CREDIT_FUNDING_CAPACITY_EXCEEDED';END IF;
  normal:=0;overdue:=0;alloc:='[]';cap:=a;
 ELSIF k='GENERAL_REPAY' THEN
  IF a IS NULL OR a<=0 OR a<>trunc(a) OR a>c.used_principal+normal+overdue THEN RAISE EXCEPTION 'CREDIT_EXCEEDS_DEBT';END IF;
  overdue:=least(overdue,a);normal:=least(normal,a-overdue);principal:=a-overdue-normal;
 ELSE
  a:=normal+overdue;
  IF a<=0 THEN RAISE EXCEPTION 'CREDIT_NO_INTEREST_DUE';END IF;
  SELECT m.mandate_id INTO mid FROM credit.fink_debit_mandate m WHERE m.contract_id=cid AND m.identity_id=actor AND m.state='ACTIVE'
   AND to_timestamp((m.payload->>'startsEpoch')::bigint)<=t AND to_timestamp((m.payload->>'endsEpoch')::bigint)>t ORDER BY m.created_at DESC LIMIT 1;
  IF mid IS NULL OR (t AT TIME ZONE 'Asia/Seoul')::date>=credit.effective_maturity(cid) THEN RAISE EXCEPTION 'CREDIT_MANDATE_REQUIRED';END IF;
  IF coalesce((SELECT enabled FROM credit.fink_interest_credit_consent WHERE contract_id=cid ORDER BY recorded_at DESC,consent_id DESC LIMIT 1),false)
   AND s->>'fds'='CLEAR' AND s->>'explanation'='CLEAR'
   AND NOT EXISTS(SELECT 1 FROM credit.invoice_balance WHERE contract_id=cid AND collection_authorized AND effective_due<(t AT TIME ZONE 'Asia/Seoul')::date AND normal_unpaid+overdue_unpaid>0)
   AND NOT EXISTS(SELECT 1 FROM credit.contract_closure WHERE contract_id=cid)
  THEN cap:=least(a,greatest(0,c.agreed_limit-c.used_principal-held));END IF;
 END IF;
 conditions:=credit.live_conditions_version(cid);
 SELECT key_id,secret INTO key FROM credit_funding_guard.approval_key WHERE enabled ORDER BY key_id LIMIT 1;
 IF key.secret IS NULL THEN RAISE EXCEPTION 'CREDIT_FUNDING_NOT_CONFIGURED';END IF;
 INSERT INTO credit.fink_funding_intent(identity_id,contract_id,kind,request_key,amount,external_account_id) VALUES(actor,cid,k,rkey,a,bank.external_account_id) RETURNING * INTO i;
 payload:=jsonb_build_object('operationId',i.intent_id::text,'contractId',cid::text,'partyId',actor::text,'memberId',credit.fink_customer_subject(actor)::text,'accountId',bank.external_account_id::text,'requestNo',i.request_no,
 'kind',k,'amount',trunc(a)::text,'overdue',trunc(overdue)::text,'normal',trunc(normal)::text,'principal',trunc(principal)::text,'borrowLimit',trunc(cap)::text,
 'expiresEpoch',(extract(epoch FROM t)::bigint+299)::text,'conditionsVersion',conditions::text,'reservationVersion',gen_random_uuid()::text,'observedEpoch',floor(extract(epoch FROM observed))::bigint::text,'mandateId',coalesce(mid::text,''));
 canonical:=credit.fink_canonical(payload);
 INSERT INTO credit.fink_funding_command(intent_id,payload,canonical_hash,signature,key_id,allocations,auth_ready)
 VALUES(i.intent_id,payload,encode(public.digest(convert_to(canonical,'UTF8'),'sha256'),'hex'),public.hmac(convert_to(canonical,'UTF8'),key.secret,'sha256'),key.key_id,alloc,k='AUTO_INTEREST');
 INSERT INTO credit.fink_funding_reservation(intent_id,contract_id,kind,amount) VALUES(i.intent_id,cid,k,CASE WHEN k='AUTO_INTEREST' THEN cap ELSE a END);
 RETURN NEXT i;
END $$;

CREATE FUNCTION credit.live_funding_authorized(actor uuid,iid uuid) RETURNS void LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
BEGIN
 IF NOT EXISTS(SELECT 1 FROM credit.fink_funding_intent WHERE intent_id=iid AND identity_id=actor AND state='PREPARED') THEN RAISE EXCEPTION 'CREDIT_FORBIDDEN';END IF;
 UPDATE credit.fink_funding_command SET auth_ready=true WHERE intent_id=iid;
END $$;
CREATE FUNCTION credit.guard_live_command() RETURNS trigger LANGUAGE plpgsql SET search_path=pg_catalog,credit,pg_temp AS $$
BEGIN
 IF TG_OP='DELETE' OR current_user<>'fink_credit_migrator' THEN RAISE EXCEPTION 'CREDIT_FUNDING_COMMAND_IMMUTABLE';END IF;
 IF TG_OP='UPDATE' AND(to_jsonb(NEW)-'auth_ready' IS DISTINCT FROM to_jsonb(OLD)-'auth_ready' OR OLD.auth_ready OR NOT NEW.auth_ready) THEN RAISE EXCEPTION 'CREDIT_FUNDING_COMMAND_IMMUTABLE';END IF;RETURN NEW;
END $$;
CREATE TRIGGER tr_live_command BEFORE INSERT OR UPDATE OR DELETE ON credit.fink_funding_command FOR EACH ROW EXECUTE FUNCTION credit.guard_live_command();
CREATE FUNCTION credit.guard_live_booking() RETURNS trigger LANGUAGE plpgsql SET search_path=pg_catalog,credit,pg_temp AS $$
BEGIN
 IF TG_OP='DELETE' OR current_user<>'fink_credit_migrator' OR NEW.transaction_id<>pg_current_xact_id() THEN RAISE EXCEPTION 'CREDIT_FINK_BOOKING_IMMUTABLE';END IF;
 IF TG_OP='UPDATE' AND(OLD.state<>'APPLYING' OR NEW.state<>'SUCCEEDED' OR to_jsonb(NEW)-'state' IS DISTINCT FROM to_jsonb(OLD)-'state') THEN RAISE EXCEPTION 'CREDIT_FINK_BOOKING_IMMUTABLE';END IF;RETURN NEW;
END $$;
CREATE TRIGGER tr_live_booking BEFORE INSERT OR UPDATE OR DELETE ON credit.fink_booking FOR EACH ROW EXECUTE FUNCTION credit.guard_live_booking();
CREATE TRIGGER tr_live_allocation_immutable BEFORE UPDATE OR DELETE ON credit.fink_invoice_allocation FOR EACH ROW EXECUTE FUNCTION credit.immutable_workflow_history();
CREATE TRIGGER tr_live_activation_immutable BEFORE UPDATE OR DELETE ON credit.fink_activation FOR EACH ROW EXECUTE FUNCTION credit.immutable_workflow_history();
CREATE TRIGGER tr_live_borrow_consent_immutable BEFORE UPDATE OR DELETE ON credit.fink_interest_credit_consent FOR EACH ROW EXECUTE FUNCTION credit.immutable_workflow_history();

-- New journals may touch real-party principal only while an owner-created booking is APPLYING in this transaction.
ALTER FUNCTION credit.assert_drawdown_journal(uuid) RENAME TO assert_test_drawdown_journal;
CREATE FUNCTION credit.assert_drawdown_journal(jid uuid) RETURNS void LANGUAGE plpgsql SET search_path=pg_catalog,credit,pg_temp AS $$
BEGIN
 IF current_user='fink_credit_migrator' AND EXISTS(SELECT 1 FROM credit.fink_booking b JOIN credit.journal j ON j.journal_id=jid
 WHERE b.transaction_id=pg_current_xact_id() AND b.state='APPLYING' AND j.operation_id=b.intent_id AND jid IN(b.loan_journal,b.payment_journal)) THEN RETURN;END IF;
 PERFORM credit.assert_test_drawdown_journal(jid);
END $$;
CREATE FUNCTION credit.guard_fink_journal() RETURNS trigger LANGUAGE plpgsql SET search_path=pg_catalog,credit,pg_temp AS $$
DECLARE j credit.journal%ROWTYPE;target uuid;
BEGIN
 IF TG_TABLE_NAME='journal' THEN IF TG_OP='DELETE' THEN j:=OLD;ELSE j:=NEW;END IF;
 ELSE target:=CASE WHEN TG_OP='DELETE' THEN OLD.journal_id ELSE NEW.journal_id END;SELECT * INTO j FROM credit.journal WHERE journal_id=target;END IF;
 IF j.event_type LIKE 'FINK_%' OR EXISTS(SELECT 1 FROM credit.fink_booking WHERE intent_id=j.operation_id) THEN
  IF TG_OP='DELETE' OR current_user<>'fink_credit_migrator' OR NOT EXISTS(SELECT 1 FROM credit.fink_booking b WHERE b.intent_id=j.operation_id AND j.journal_id IN(b.loan_journal,b.payment_journal) AND b.state='APPLYING' AND b.transaction_id=pg_current_xact_id()) THEN RAISE EXCEPTION 'CREDIT_FINK_JOURNAL_FORBIDDEN';END IF;
 END IF;
 IF TG_OP='DELETE' THEN RETURN OLD;ELSE RETURN NEW;END IF;
END $$;
CREATE TRIGGER tr_fink_journal BEFORE INSERT OR UPDATE OR DELETE ON credit.journal FOR EACH ROW EXECUTE FUNCTION credit.guard_fink_journal();
CREATE TRIGGER tr_fink_line BEFORE INSERT OR UPDATE OR DELETE ON credit.journal_line FOR EACH ROW EXECUTE FUNCTION credit.guard_fink_journal();

CREATE FUNCTION credit.commit_live_funding(tok uuid,iid uuid,body text,sig bytea,kid text) RETURNS uuid
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
DECLARE i credit.fink_funding_intent%ROWTYPE;c credit.loan_contract%ROWTYPE;cmd credit.fink_funding_command%ROWTYPE;r jsonb;old credit.fink_booking%ROWTYPE;
 n numeric;o numeric;p numeric;b numeric;paid numeric;left_n numeric;left_o numeric;item jsonb;invoice uuid;normal_piece numeric;overdue_piece numeric;
 loan uuid;payment uuid;clearing uuid;normal_income uuid;overdue_income uuid;moment timestamptz;t timestamptz;expected jsonb;line integer:=2;
BEGIN
 -- Verification locks contract then intent and checks fencing BEFORE any financial write.
 r:=credit.accept_fink_bank_receipt(tok,iid,body,sig,kid);
 SELECT * INTO i FROM credit.fink_funding_intent WHERE intent_id=iid FOR UPDATE;
 SELECT * INTO c FROM credit.loan_contract WHERE contract_id=i.contract_id FOR UPDATE;
 SELECT * INTO cmd FROM credit.fink_funding_command WHERE intent_id=iid;
 IF cmd.intent_id IS NULL OR r->>'approvalHash' IS DISTINCT FROM cmd.canonical_hash THEN RAISE EXCEPTION 'CREDIT_BANK_RECEIPT_MISMATCH';END IF;
 SELECT * INTO old FROM credit.fink_booking WHERE intent_id=iid;
 IF FOUND THEN IF old.state<>'SUCCEEDED' THEN RAISE EXCEPTION 'CREDIT_FINK_BOOKING_INCOMPLETE';END IF;RETURN coalesce(old.loan_journal,old.payment_journal,iid);END IF;
 IF i.state<>'REMOTE_CONFIRMED' OR c.status<>'ACTIVE' OR NOT EXISTS(SELECT 1 FROM credit.fink_funding_reservation WHERE intent_id=iid AND status='HELD') THEN RAISE EXCEPTION 'CREDIT_FUNDING_TRANSITION_REJECTED';END IF;
 n:=(cmd.payload->>'normal')::numeric;o:=(cmd.payload->>'overdue')::numeric;p:=(cmd.payload->>'principal')::numeric;
 b:=(r->>'borrowed')::numeric;paid:=(r->>'paid')::numeric;moment:=(r->>'occurredAt')::timestamptz;
 IF b>(cmd.payload->>'borrowLimit')::numeric OR (i.kind='DRAW' AND(b<>i.amount OR paid<>0))
 OR(i.kind='GENERAL_REPAY' AND(b<>0 OR paid<>i.amount)) OR(i.kind='AUTO_INTEREST' AND(p<>0 OR paid>i.amount OR paid<>(r->>'cashUsed')::numeric+b))
 THEN RAISE EXCEPTION 'CREDIT_BANK_RECEIPT_MISMATCH';END IF;
 IF i.kind='AUTO_INTEREST' THEN o:=least(o,paid);n:=least(n,paid-o);END IF;
 IF n+o+p<>paid OR c.used_principal+b-p NOT BETWEEN 0 AND c.agreed_limit THEN RAISE EXCEPTION 'CREDIT_ALLOCATION_CHANGED';END IF;
 IF EXISTS(SELECT 1 FROM credit.daily_interest WHERE contract_id=c.contract_id AND business_date>=(moment AT TIME ZONE 'Asia/Seoul')::date) THEN RAISE EXCEPTION 'CREDIT_HISTORICAL_CLOSE_CONFLICT';END IF;
 SELECT clearing_account INTO clearing FROM credit.fink_bank_account WHERE contract_id=c.contract_id;
 SELECT ledger_account_id INTO normal_income FROM credit.ledger_account WHERE code='CREDIT_NORMAL_INTEREST';
 SELECT ledger_account_id INTO overdue_income FROM credit.ledger_account WHERE code='CREDIT_OVERDUE_INTEREST';
 IF clearing IS NULL OR normal_income IS NULL OR overdue_income IS NULL THEN RAISE EXCEPTION 'CREDIT_LEDGER_INTEGRITY_FAILURE';END IF;
 PERFORM ledger_account_id FROM credit.ledger_account WHERE ledger_account_id IN(c.principal_ledger_account_id,clearing,normal_income,overdue_income) ORDER BY ledger_account_id FOR UPDATE;
 IF b>0 THEN loan:=gen_random_uuid();END IF;IF paid>0 THEN payment:=gen_random_uuid();END IF;
 INSERT INTO credit.fink_booking(intent_id,contract_id,lease_token,principal_before,principal_after,normal_paid,overdue_paid,principal_paid,borrowed,loan_journal,payment_journal,state)
 VALUES(iid,c.contract_id,tok,c.used_principal,c.used_principal+b-p,n,o,p,b,loan,payment,'APPLYING');
 -- Reserve list is immutable. Allocate all overdue first, then normal, preserving invoice order.
 left_o:=o;left_n:=n;
 FOR item IN SELECT value FROM jsonb_array_elements(cmd.allocations) LOOP
  overdue_piece:=least(left_o,(item->>'overdue')::numeric);left_o:=left_o-overdue_piece;
  normal_piece:=least(left_n,(item->>'normal')::numeric);left_n:=left_n-normal_piece;invoice:=(item->>'invoiceId')::uuid;
  IF overdue_piece+normal_piece>0 THEN
   INSERT INTO credit.fink_invoice_allocation VALUES(iid,invoice,normal_piece,overdue_piece);
  END IF;
 END LOOP;
 IF left_o<>0 OR left_n<>0 OR EXISTS(SELECT 1 FROM credit.invoice_balance WHERE contract_id=c.contract_id AND(normal_unpaid<0 OR overdue_unpaid<0)) THEN RAISE EXCEPTION 'CREDIT_ALLOCATION_CHANGED';END IF;
 IF loan IS NOT NULL THEN
  INSERT INTO credit.journal(journal_id,operation_id,operation_leg,event_type,business_date,occurred_at) VALUES(loan,iid,'LOAN','FINK_LOAN',(moment AT TIME ZONE 'Asia/Seoul')::date,moment);
  INSERT INTO credit.journal_line VALUES(loan,1,c.principal_ledger_account_id,b,0),(loan,2,clearing,0,b);
  UPDATE credit.journal SET status='POSTED',posted_at=clock_timestamp() WHERE journal_id=loan;
 END IF;
 IF payment IS NOT NULL THEN
  INSERT INTO credit.journal(journal_id,operation_id,operation_leg,event_type,business_date,occurred_at) VALUES(payment,iid,'PAYMENT','FINK_PAYMENT',(moment AT TIME ZONE 'Asia/Seoul')::date,moment);
  INSERT INTO credit.journal_line VALUES(payment,1,clearing,paid,0);
  IF p>0 THEN INSERT INTO credit.journal_line VALUES(payment,line,c.principal_ledger_account_id,0,p);line:=line+1;END IF;
  IF n>0 THEN INSERT INTO credit.journal_line VALUES(payment,line,normal_income,0,n);line:=line+1;END IF;
  IF o>0 THEN INSERT INTO credit.journal_line VALUES(payment,line,overdue_income,0,o);END IF;
  UPDATE credit.journal SET status='POSTED',posted_at=clock_timestamp() WHERE journal_id=payment;
 END IF;
 t:=clock_timestamp();IF i.lease_token IS DISTINCT FROM tok OR i.lease_until<=t THEN RAISE EXCEPTION 'CREDIT_FUNDING_LEASE_LOST';END IF;
 expected:=to_jsonb(c)||jsonb_build_object('used_principal',c.used_principal+b-p,'version',c.version+1,'updated_at',t);
 INSERT INTO credit_funding_guard.contract_write(contract_id,before_state,after_state) VALUES(c.contract_id,to_jsonb(c),expected);
 UPDATE credit.loan_contract SET used_principal=used_principal+b-p,version=version+1,updated_at=t WHERE contract_id=c.contract_id;
 UPDATE credit.fink_booking SET state='SUCCEEDED' WHERE intent_id=iid;
 UPDATE credit.fink_funding_reservation SET status='CONSUMED' WHERE intent_id=iid;
 UPDATE credit.fink_funding_intent SET state='CREDIT_COMMITTED',local_journal_id=coalesce(loan,payment),lease_until=clock_timestamp(),last_error=NULL WHERE intent_id=iid;
 RETURN coalesce(loan,payment,iid);
END $$;

REVOKE ALL ON credit.fink_activation,credit.fink_bank_account,credit.fink_debit_mandate,credit.fink_interest_credit_consent,credit.fink_funding_command,credit.fink_booking,credit.fink_invoice_allocation FROM PUBLIC,fink_credit_app;
GRANT SELECT ON credit.fink_activation,credit.fink_bank_account,credit.fink_debit_mandate,credit.fink_interest_credit_consent,credit.fink_funding_command,credit.fink_booking,credit.fink_invoice_allocation TO fink_credit_app;
REVOKE ALL ON FUNCTION credit.fink_canonical(jsonb),credit.require_live_snapshot(uuid,bigint,jsonb,boolean),credit.guard_live_command(),credit.guard_live_booking(),credit.guard_fink_journal() FROM PUBLIC,fink_credit_app;
REVOKE ALL ON FUNCTION credit.live_conditions_version(uuid) FROM PUBLIC,fink_credit_app;
REVOKE ALL ON FUNCTION credit.activate_live_contract(uuid,uuid,uuid,uuid,jsonb,timestamptz),credit.prepare_live_funding(uuid,uuid,text,numeric,text,jsonb,timestamptz),credit.live_funding_authorized(uuid,uuid),credit.commit_live_funding(uuid,uuid,text,bytea,text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION credit.activate_live_contract(uuid,uuid,uuid,uuid,jsonb,timestamptz),credit.prepare_live_funding(uuid,uuid,text,numeric,text,jsonb,timestamptz),credit.live_funding_authorized(uuid,uuid),credit.commit_live_funding(uuid,uuid,text,bytea,text) TO fink_credit_app;

-- Preserve original TEST semantics; FINK changes require exact, private transaction-bound row images.
CREATE OR REPLACE FUNCTION credit.protect_loan_contract() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP='UPDATE' AND EXISTS(SELECT 1 FROM credit.party WHERE party_id=OLD.member_id AND source='FINK') THEN
        IF current_user<>'fink_credit_migrator' THEN
            RAISE EXCEPTION 'CREDIT_LIVE_DEPENDENCY_UNAVAILABLE';
        ELSIF NOT credit.live_write_allowed(to_jsonb(OLD),to_jsonb(NEW)) THEN
            RAISE EXCEPTION 'CREDIT_LIVE_DEPENDENCY_UNAVAILABLE';
        END IF;RETURN NEW;
    END IF;
    IF TG_OP='DELETE' THEN RAISE EXCEPTION 'CREDIT_CONTRACT_DELETE_FORBIDDEN'; END IF;
    IF TG_OP='INSERT' THEN
        IF NEW.version<>0 THEN RAISE EXCEPTION 'CREDIT_CONTRACT_INITIAL_VERSION'; END IF;
        UPDATE credit.ledger_account SET code=code WHERE ledger_account_id=NEW.principal_ledger_account_id;
        IF NOT EXISTS(SELECT 1 FROM credit.ledger_account WHERE ledger_account_id=NEW.principal_ledger_account_id
            AND account_class='ASSET' AND normal_side='DEBIT' AND currency='KRW' AND customer_account_id IS NULL) THEN
            RAISE EXCEPTION 'CREDIT_PRINCIPAL_ACCOUNT_REQUIRED';
        END IF;
    ELSE
        IF ROW(NEW.contract_id,NEW.member_id,NEW.principal_ledger_account_id,NEW.agreed_limit,
               NEW.start_date,NEW.maturity_date,NEW.annual_rate,NEW.payment_day,NEW.created_at)
           IS DISTINCT FROM ROW(OLD.contract_id,OLD.member_id,OLD.principal_ledger_account_id,OLD.agreed_limit,
               OLD.start_date,OLD.maturity_date,OLD.annual_rate,OLD.payment_day,OLD.created_at) THEN
            RAISE EXCEPTION 'CREDIT_CONTRACT_TERMS_IMMUTABLE';
        END IF;
        IF NEW.version<>OLD.version+1 OR NEW.updated_at<OLD.updated_at THEN
            RAISE EXCEPTION 'CREDIT_CONTRACT_VERSION_CONFLICT';
        END IF;
        IF NEW.used_principal IS DISTINCT FROM OLD.used_principal AND NOT (
            current_user='fink_credit_migrator' AND NEW.status=OLD.status AND EXISTS(
                SELECT 1 FROM credit.drawdown_operation o WHERE o.contract_id=OLD.contract_id
                  AND o.transaction_id=pg_current_xact_id() AND o.status='EXECUTING'
                  AND o.principal_before=OLD.used_principal AND o.principal_after=NEW.used_principal
                  AND o.principal_after=(CASE WHEN o.operation_kind='REPAYMENT' THEN o.principal_before-o.amount ELSE o.principal_before+o.amount END)
                  AND o.contract_version_before=OLD.version AND o.contract_version_after=NEW.version)) THEN
            RAISE EXCEPTION 'CREDIT_PRINCIPAL_ENGINE_NOT_IMPLEMENTED';
        END IF;
        IF NEW.status<>OLD.status AND NOT((OLD.status='AGREEMENT_PENDING' AND NEW.status='ACTIVE')
            OR (OLD.status='ACTIVE' AND NEW.status='CLOSED')) THEN
            RAISE EXCEPTION 'CREDIT_INVALID_CONTRACT_TRANSITION';
        END IF;
    END IF;
    RETURN NEW;
END $$;
CREATE OR REPLACE FUNCTION credit.guard_live_contract() RETURNS trigger LANGUAGE plpgsql SET search_path=pg_catalog,credit,pg_temp AS $$
BEGIN
 IF EXISTS(SELECT 1 FROM credit.party WHERE party_id=NEW.member_id AND source='FINK') THEN
  IF TG_OP<>'INSERT' THEN
   IF current_user<>'fink_credit_migrator' THEN RAISE EXCEPTION 'CREDIT_LIVE_DEPENDENCY_UNAVAILABLE';
   ELSIF NOT credit.live_write_allowed(to_jsonb(OLD),to_jsonb(NEW)) THEN RAISE EXCEPTION 'CREDIT_LIVE_DEPENDENCY_UNAVAILABLE';END IF;RETURN NEW;
  END IF;
  IF current_user<>'fink_credit_migrator' OR NEW.status<>'AGREEMENT_PENDING' OR NEW.used_principal<>0
   OR NOT EXISTS(SELECT 1 FROM credit.loan_application a JOIN credit.fink_application_binding b USING(application_id)
     WHERE b.pending_contract_id=NEW.contract_id AND a.member_id=NEW.member_id AND b.identity_id=a.member_id AND a.status='APPROVED'
     AND a.approved_limit=NEW.agreed_limit AND a.approved_rate=NEW.annual_rate AND a.payment_day=NEW.payment_day)
  THEN RAISE EXCEPTION 'CREDIT_LIVE_DEPENDENCY_UNAVAILABLE'; END IF;
 END IF;
 RETURN NEW;
END $$;
