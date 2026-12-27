-- Approved for private PostgreSQL only. Never run init.sql or this file on team databases.
BEGIN;
DO $$ BEGIN
 IF current_database() !~ '^fink_bank_isolated_[a-f0-9]{32}$'
 OR host(inet_server_addr())<>'127.0.0.1' OR inet_server_port()=15432
 THEN RAISE EXCEPTION 'CREDIT_BANK_DATABASE_REJECTED';END IF;
 IF NOT EXISTS(SELECT 1 FROM pg_roles WHERE rolname='fink_ledger_app') THEN CREATE ROLE fink_ledger_app NOLOGIN;END IF;
END $$;
CREATE EXTENSION IF NOT EXISTS pgcrypto;
CREATE SCHEMA credit_bank_guard;
REVOKE ALL ON SCHEMA credit_bank_guard FROM PUBLIC,fink_ledger_app;
CREATE TABLE credit_bank_guard.signing_key(
 key_id text PRIMARY KEY,purpose text NOT NULL CHECK(purpose IN('CREDIT_APPROVAL','BANK_AUTH','BANK_RESULT')),
 secret bytea NOT NULL CHECK(octet_length(secret)>=32),enabled boolean NOT NULL DEFAULT true
);
REVOKE ALL ON credit_bank_guard.signing_key FROM PUBLIC,fink_ledger_app;

CREATE TABLE public.credit_account_lifecycle(
 account_id bigint PRIMARY KEY REFERENCES public.account(account_id),
 state text NOT NULL CHECK(state IN('ACTIVE','CLOSED','UNKNOWN')),
 version bigint NOT NULL DEFAULT 1 CHECK(version>0),credential_version uuid NOT NULL DEFAULT gen_random_uuid(),
 effective_at timestamptz NOT NULL DEFAULT clock_timestamp(),source_reference varchar(36) NOT NULL
);
CREATE FUNCTION credit_bank_guard.account_opened() RETURNS trigger LANGUAGE plpgsql SECURITY DEFINER
SET search_path=pg_catalog,pg_temp AS $$ BEGIN
 INSERT INTO public.credit_account_lifecycle(account_id,state,source_reference) VALUES(NEW.account_id,'ACTIVE',coalesce(NEW.request_id,'INSERT:'||NEW.account_id::text));
 RETURN NEW;
END $$;
CREATE FUNCTION credit_bank_guard.credential_changed() RETURNS trigger LANGUAGE plpgsql SECURITY DEFINER
SET search_path=pg_catalog,pg_temp AS $$ BEGIN
 IF NEW.password_hash IS DISTINCT FROM OLD.password_hash THEN
  UPDATE public.credit_account_lifecycle SET credential_version=gen_random_uuid(),version=version+1,effective_at=clock_timestamp() WHERE account_id=NEW.account_id;
 END IF;RETURN NEW;
END $$;
CREATE TRIGGER tr_credit_account_opened AFTER INSERT ON public.account FOR EACH ROW EXECUTE FUNCTION credit_bank_guard.account_opened();
CREATE TRIGGER tr_credit_credential_changed AFTER UPDATE OF password_hash ON public.account FOR EACH ROW EXECUTE FUNCTION credit_bank_guard.credential_changed();
-- No backfill: existing account rows have no lifecycle until separately approved evidence exists.

CREATE TABLE public.credit_funding_authorization(
 operation_id uuid PRIMARY KEY,contract_id uuid NOT NULL,party_id uuid NOT NULL,
 member_id bigint NOT NULL REFERENCES public.member(member_id),account_id bigint NOT NULL REFERENCES public.account(account_id),
 request_no varchar(30) NOT NULL UNIQUE CHECK(request_no ~ '^[A-Za-z0-9._:-]{1,30}$'),
 kind text NOT NULL CHECK(kind IN('DRAW','GENERAL_REPAY','AUTO_INTEREST')),
 amount numeric(18,0) NOT NULL CHECK(amount>0),payload jsonb NOT NULL,
 payload_hash bytea NOT NULL CHECK(octet_length(payload_hash)=32),key_id text NOT NULL,
 issued_at timestamptz NOT NULL DEFAULT clock_timestamp(),expires_at timestamptz NOT NULL,
 CHECK(expires_at>issued_at)
);
CREATE TABLE public.credit_account_delegation(
 operation_id uuid PRIMARY KEY REFERENCES public.credit_funding_authorization(operation_id),
 credential_version uuid NOT NULL,issued_at timestamptz NOT NULL DEFAULT clock_timestamp(),
 expires_at timestamptz NOT NULL,consumed_tx_no varchar(30) UNIQUE REFERENCES public.ledger(tx_no),
 CHECK(expires_at>issued_at AND expires_at<=issued_at+interval '5 minutes')
);
CREATE TABLE public.credit_funding_result(
 operation_id uuid PRIMARY KEY REFERENCES public.credit_funding_authorization(operation_id),request_no varchar(30) NOT NULL UNIQUE,
 cash_used numeric(18,0) NOT NULL CHECK(cash_used>=0),borrowed numeric(18,0) NOT NULL CHECK(borrowed>=0),
 paid numeric(18,0) NOT NULL CHECK(paid>=0),balance_after numeric(18,0) NOT NULL CHECK(balance_after>=0),
 status text NOT NULL CHECK(status IN('SUCCEEDED','NO_FUNDS')),committed_at timestamptz NOT NULL DEFAULT clock_timestamp()
);
CREATE TABLE public.credit_funding_leg(
 operation_id uuid NOT NULL REFERENCES public.credit_funding_result(operation_id),
 kind text NOT NULL CHECK(kind IN('CREDIT','DEBIT')),request_no varchar(30) NOT NULL UNIQUE,
 tx_no varchar(30) NOT NULL UNIQUE REFERENCES public.ledger(tx_no),amount numeric(18,0) NOT NULL CHECK(amount>0),
 PRIMARY KEY(operation_id,kind)
);
-- Parent and child request numbers are immutable; ordinary ledger_request_link is unchanged.

CREATE FUNCTION credit_bank_guard.immutable() RETURNS trigger LANGUAGE plpgsql SET search_path=pg_catalog,pg_temp AS $$
BEGIN RAISE EXCEPTION 'CREDIT_BANK_RECORD_IMMUTABLE';END $$;
CREATE TRIGGER tr_credit_authorization_immutable BEFORE UPDATE OR DELETE ON public.credit_funding_authorization FOR EACH ROW EXECUTE FUNCTION credit_bank_guard.immutable();
CREATE TRIGGER tr_credit_result_immutable BEFORE UPDATE OR DELETE ON public.credit_funding_result FOR EACH ROW EXECUTE FUNCTION credit_bank_guard.immutable();
CREATE TRIGGER tr_credit_leg_immutable BEFORE UPDATE OR DELETE ON public.credit_funding_leg FOR EACH ROW EXECUTE FUNCTION credit_bank_guard.immutable();

CREATE FUNCTION credit_bank_guard.canonical(p jsonb) RETURNS text LANGUAGE plpgsql IMMUTABLE SET search_path=pg_catalog,pg_temp AS $$
DECLARE keys text[]:=ARRAY['operationId','contractId','partyId','memberId','accountId','requestNo','kind','amount','overdue','normal','principal','borrowLimit','expiresEpoch','conditionsVersion','reservationVersion','observedEpoch','mandateId'];k text;s text:='FINK-FUNDING-V1';
BEGIN
 FOREACH k IN ARRAY keys LOOP
  IF NOT(p ? k) OR p->>k IS NULL OR p->>k ~ '[|\r\n]' OR length(p->>k)>128 THEN RAISE EXCEPTION 'CREDIT_APPROVAL_INVALID';END IF;
  s:=s||'|'||(p->>k);
 END LOOP;RETURN s;
END $$;
CREATE FUNCTION public.credit_import_authorization(p jsonb,sig bytea,kid text) RETURNS uuid LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,pg_temp AS $$
DECLARE secret_key bytea;canonical text;hash bytea;existing bytea;op uuid;a numeric;expiry timestamptz;t timestamptz:=clock_timestamp();
BEGIN
 SELECT secret INTO secret_key FROM credit_bank_guard.signing_key WHERE key_id=kid AND purpose='CREDIT_APPROVAL' AND enabled;
 canonical:=credit_bank_guard.canonical(p);
 IF secret_key IS NULL OR sig IS NULL OR public.hmac(convert_to(canonical,'UTF8'),secret_key,'sha256') IS DISTINCT FROM sig THEN RAISE EXCEPTION 'CREDIT_APPROVAL_UNTRUSTED';END IF;
 hash:=public.digest(convert_to(canonical,'UTF8'),'sha256');op:=(p->>'operationId')::uuid;
 PERFORM pg_advisory_xact_lock(hashtextextended(op::text,713));
 SELECT payload_hash INTO existing FROM public.credit_funding_authorization WHERE operation_id=op;
 IF FOUND THEN IF existing IS DISTINCT FROM hash THEN RAISE EXCEPTION 'CREDIT_REQUEST_CONFLICT';END IF;RETURN op;END IF;
 IF p->>'amount' !~ '^[0-9]+$' OR p->>'overdue' !~ '^[0-9]+$' OR p->>'normal' !~ '^[0-9]+$' OR p->>'principal' !~ '^[0-9]+$' OR p->>'borrowLimit' !~ '^[0-9]+$' THEN RAISE EXCEPTION 'CREDIT_APPROVAL_INVALID';END IF;
 a:=(p->>'amount')::numeric;expiry:=to_timestamp((p->>'expiresEpoch')::bigint);
 IF a<=0 OR a<>trunc(a) OR expiry<=t OR expiry>t+interval '5 minutes'
 OR NOT EXISTS(SELECT 1 FROM public.account WHERE account_id=(p->>'accountId')::bigint AND member_id=(p->>'memberId')::bigint)
 OR NOT EXISTS(SELECT 1 FROM public.credit_account_lifecycle WHERE account_id=(p->>'accountId')::bigint AND state='ACTIVE') THEN RAISE EXCEPTION 'CREDIT_APPROVAL_INVALID';END IF;
 IF (p->>'kind') IN('GENERAL_REPAY','AUTO_INTEREST') AND
 ((p->>'overdue')::numeric<0 OR(p->>'normal')::numeric<0 OR(p->>'principal')::numeric<0 OR(p->>'overdue')::numeric+(p->>'normal')::numeric+(p->>'principal')::numeric<>a) THEN RAISE EXCEPTION 'CREDIT_ALLOCATION_INVALID';END IF;
 IF (p->>'kind')='AUTO_INTEREST' AND (p->>'principal')::numeric<>0 THEN RAISE EXCEPTION 'CREDIT_ALLOCATION_INVALID';END IF;
 IF (p->>'borrowLimit')::numeric<0 OR(p->>'borrowLimit')::numeric>a THEN RAISE EXCEPTION 'CREDIT_APPROVAL_INVALID';END IF;
 INSERT INTO public.credit_funding_authorization(operation_id,contract_id,party_id,member_id,account_id,request_no,kind,amount,payload,payload_hash,key_id,expires_at)
 VALUES(op,(p->>'contractId')::uuid,(p->>'partyId')::uuid,(p->>'memberId')::bigint,(p->>'accountId')::bigint,p->>'requestNo',p->>'kind',a,p,hash,kid,expiry);RETURN op;
END $$;

CREATE FUNCTION public.credit_register_delegation(op uuid,credential uuid,expiry_epoch bigint,sig bytea,kid text) RETURNS void LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,pg_temp AS $$
DECLARE key bytea;a public.credit_funding_authorization%ROWTYPE;t timestamptz:=clock_timestamp();expiry timestamptz:=to_timestamp(expiry_epoch);
BEGIN
 SELECT * INTO a FROM public.credit_funding_authorization WHERE operation_id=op;
 SELECT secret INTO key FROM credit_bank_guard.signing_key WHERE key_id=kid AND purpose='BANK_AUTH' AND enabled;
 IF a.operation_id IS NULL OR key IS NULL OR sig IS NULL OR public.hmac(convert_to('FINK-AUTH-V1|'||op::text||'|'||credential::text||'|'||expiry_epoch::text,'UTF8'),key,'sha256') IS DISTINCT FROM sig
 OR expiry<=t OR expiry>t+interval '5 minutes' OR expiry>a.expires_at
 OR NOT EXISTS(SELECT 1 FROM public.credit_account_lifecycle WHERE account_id=a.account_id AND credential_version=credential AND state='ACTIVE') THEN RAISE EXCEPTION 'CREDIT_AUTH_UNTRUSTED';END IF;
 INSERT INTO public.credit_account_delegation(operation_id,credential_version,expires_at) VALUES(op,credential,expiry)
 ON CONFLICT(operation_id) DO NOTHING;
END $$;
REVOKE ALL ON public.credit_account_lifecycle,public.credit_funding_authorization,public.credit_account_delegation,public.credit_funding_result,public.credit_funding_leg FROM PUBLIC;
REVOKE ALL ON public.credit_account_lifecycle,public.credit_funding_authorization,public.credit_account_delegation,public.credit_funding_result,public.credit_funding_leg FROM fink_ledger_app;
GRANT SELECT ON public.credit_account_lifecycle,public.credit_funding_authorization,public.credit_account_delegation,public.credit_funding_result,public.credit_funding_leg TO fink_ledger_app;
-- Direct table execution/consumption grants stay absent; only checked functions below may write.
REVOKE ALL ON ALL FUNCTIONS IN SCHEMA credit_bank_guard FROM PUBLIC,fink_ledger_app;
REVOKE ALL ON FUNCTION public.credit_import_authorization(jsonb,bytea,text),public.credit_register_delegation(uuid,uuid,bigint,bytea,text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.credit_import_authorization(jsonb,bytea,text),public.credit_register_delegation(uuid,uuid,bigint,bytea,text) TO fink_ledger_app;
CREATE FUNCTION public.credit_lock_funding(op uuid) RETURNS SETOF public.credit_funding_authorization LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,pg_temp AS $$
DECLARE a public.credit_funding_authorization%ROWTYPE;d public.credit_account_delegation%ROWTYPE;
BEGIN
 IF current_setting('transaction_isolation')<>'serializable' THEN RAISE EXCEPTION 'CREDIT_SERIALIZABLE_REQUIRED';END IF;
 PERFORM pg_advisory_xact_lock(hashtextextended(op::text,713));
 SELECT * INTO a FROM public.credit_funding_authorization WHERE operation_id=op;
 IF a.operation_id IS NULL THEN RAISE EXCEPTION 'CREDIT_APPROVAL_UNTRUSTED';END IF;
 PERFORM account_id FROM public.account WHERE account_id=a.account_id AND member_id=a.member_id FOR UPDATE;
 IF NOT FOUND THEN RAISE EXCEPTION 'CREDIT_OWNER_MISMATCH';END IF;
 IF coalesce((SELECT withdrawn FROM public.profile WHERE member_id=a.member_id ORDER BY version DESC,profile_id DESC LIMIT 1),true) THEN RAISE EXCEPTION 'CREDIT_MEMBER_UNAVAILABLE';END IF;
 SELECT * INTO d FROM public.credit_account_delegation WHERE operation_id=op FOR UPDATE;
 IF a.expires_at<=clock_timestamp() THEN RAISE EXCEPTION 'CREDIT_AUTH_UNTRUSTED';END IF;
 IF a.kind='AUTO_INTEREST' THEN
  IF NOT public.credit_mandate_valid(a.operation_id) THEN RAISE EXCEPTION 'CREDIT_MANDATE_REQUIRED';END IF;
 ELSE
  IF d.operation_id IS NULL OR d.consumed_tx_no IS NOT NULL OR d.expires_at<=clock_timestamp()
  OR NOT EXISTS(SELECT 1 FROM public.credit_account_lifecycle WHERE account_id=a.account_id AND state='ACTIVE' AND credential_version=d.credential_version) THEN RAISE EXCEPTION 'CREDIT_AUTH_UNTRUSTED';END IF;
 END IF;
 IF a.kind='DRAW' AND (to_timestamp((a.payload->>'observedEpoch')::bigint)>clock_timestamp() OR clock_timestamp()-to_timestamp((a.payload->>'observedEpoch')::bigint)>=interval '60 seconds') THEN RAISE EXCEPTION 'CREDIT_RESTRICTION_STALE';END IF;
 RETURN NEXT a;
END $$;
CREATE FUNCTION public.credit_finish_funding(op uuid,tx varchar) RETURNS void LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,pg_temp AS $$
DECLARE a public.credit_funding_authorization%ROWTYPE;l public.ledger%ROWTYPE;expected text;child text;
BEGIN
 SELECT * INTO a FROM public.credit_lock_funding(op);
 IF a.kind NOT IN('DRAW','GENERAL_REPAY') THEN RAISE EXCEPTION 'CREDIT_MANDATE_REQUIRED';END IF;
 expected:=CASE WHEN a.kind='DRAW' THEN '입금' ELSE '출금' END;
 SELECT * INTO l FROM public.ledger WHERE tx_no=tx;
 IF l.tx_no IS NULL OR l.account_id<>a.account_id OR l.amount<>a.amount OR l.entry_type<>expected OR l.balance_after<0
 OR NOT EXISTS(SELECT 1 FROM public.ledger WHERE tx_no=tx AND xmin::text=pg_current_xact_id()::text)
 THEN RAISE EXCEPTION 'CREDIT_BANK_POSTING_MISMATCH';END IF;
 child:=(CASE WHEN a.kind='DRAW' THEN 'CI' ELSE 'CD' END)||substr(encode(public.digest(op::text,'sha256'),'hex'),1,28);
 IF NOT EXISTS(SELECT 1 FROM public.ledger_request_link WHERE request_no=child AND tx_no=tx AND account_id=a.account_id AND member_id=a.member_id) THEN RAISE EXCEPTION 'CREDIT_BANK_LINK_MISMATCH';END IF;
 INSERT INTO public.credit_funding_result(operation_id,request_no,cash_used,borrowed,paid,balance_after,status)
 VALUES(op,a.request_no,CASE WHEN a.kind='DRAW' THEN 0 ELSE a.amount END,CASE WHEN a.kind='DRAW' THEN a.amount ELSE 0 END,CASE WHEN a.kind='DRAW' THEN 0 ELSE a.amount END,l.balance_after,'SUCCEEDED');
 INSERT INTO public.credit_funding_leg VALUES(op,CASE WHEN a.kind='DRAW' THEN 'CREDIT' ELSE 'DEBIT' END,child,tx,a.amount);
 UPDATE public.credit_account_delegation SET consumed_tx_no=tx WHERE operation_id=op;
END $$;
REVOKE ALL ON FUNCTION public.credit_lock_funding(uuid),public.credit_finish_funding(uuid,varchar) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.credit_lock_funding(uuid),public.credit_finish_funding(uuid,varchar) TO fink_ledger_app;
CREATE FUNCTION public.credit_lookup_funding(p jsonb,sig bytea,kid text) RETURNS uuid LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,pg_temp AS $$
DECLARE key bytea;body text;op uuid;expected bytea;
BEGIN
 SELECT secret INTO key FROM credit_bank_guard.signing_key WHERE key_id=kid AND purpose='CREDIT_APPROVAL';
 body:=credit_bank_guard.canonical(p);
 IF key IS NULL OR sig IS NULL OR public.hmac(convert_to(body,'UTF8'),key,'sha256') IS DISTINCT FROM sig THEN RAISE EXCEPTION 'CREDIT_APPROVAL_UNTRUSTED';END IF;
 op:=(p->>'operationId')::uuid;
 SELECT payload_hash INTO expected FROM public.credit_funding_authorization WHERE operation_id=op;
 IF NOT FOUND THEN RETURN NULL;END IF;
 IF expected IS DISTINCT FROM public.digest(convert_to(body,'UTF8'),'sha256') THEN RAISE EXCEPTION 'CREDIT_REQUEST_CONFLICT';END IF;
 RETURN op;
END $$;
REVOKE ALL ON FUNCTION public.credit_lookup_funding(jsonb,bytea,text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.credit_lookup_funding(jsonb,bytea,text) TO fink_ledger_app;
CREATE TABLE public.credit_interest_debit_mandate(
 mandate_id uuid PRIMARY KEY,contract_id uuid NOT NULL,party_id uuid NOT NULL,member_id bigint NOT NULL REFERENCES public.member,
 account_id bigint NOT NULL REFERENCES public.account,credential_version uuid NOT NULL,
 starts_at timestamptz NOT NULL,ends_at timestamptz NOT NULL,ceiling numeric(18,0) NOT NULL CHECK(ceiling>0),
 conditions_version uuid NOT NULL,payload_hash bytea NOT NULL CHECK(octet_length(payload_hash)=32),
 state text NOT NULL DEFAULT 'ACTIVE' CHECK(state IN('ACTIVE','REVOKED')),revoked_at timestamptz,
 CHECK(ends_at>starts_at),CHECK((state='ACTIVE')=(revoked_at IS NULL))
);
CREATE FUNCTION credit_bank_guard.mandate_body(p jsonb) RETURNS text LANGUAGE plpgsql IMMUTABLE SET search_path=pg_catalog,pg_temp AS $$
DECLARE fields text[]:=ARRAY['mandateId','contractId','partyId','memberId','accountId','credentialVersion','contractStartEpoch','contractEndEpoch','startsEpoch','endsEpoch','ceiling','conditionsVersion'];k text;body text:='FINK-INTEREST-MANDATE-V1';
BEGIN FOREACH k IN ARRAY fields LOOP IF p->>k IS NULL OR p->>k ~ '[|\r\n]' OR length(p->>k)>128 THEN RAISE EXCEPTION 'CREDIT_MANDATE_INVALID';END IF;body:=body||'|'||(p->>k);END LOOP;RETURN body;END $$;
CREATE FUNCTION public.credit_check_mandate_source(p jsonb,sig bytea,kid text) RETURNS uuid LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,pg_temp AS $$
DECLARE key bytea;body text:=credit_bank_guard.mandate_body(p);
BEGIN
 SELECT secret INTO key FROM credit_bank_guard.signing_key WHERE key_id=kid AND purpose='CREDIT_APPROVAL' AND enabled;
 IF key IS NULL OR sig IS NULL OR public.hmac(convert_to(body,'UTF8'),key,'sha256') IS DISTINCT FROM sig THEN RAISE EXCEPTION 'CREDIT_MANDATE_UNTRUSTED';END IF;
 IF NOT EXISTS(SELECT 1 FROM public.account a JOIN public.credit_account_lifecycle s USING(account_id) WHERE a.account_id=(p->>'accountId')::bigint AND a.member_id=(p->>'memberId')::bigint AND s.state='ACTIVE' AND s.credential_version=(p->>'credentialVersion')::uuid) THEN RAISE EXCEPTION 'CREDIT_MANDATE_INVALID';END IF;
 RETURN (p->>'mandateId')::uuid;
END $$;
CREATE FUNCTION public.credit_register_mandate(p jsonb,credit_sig bytea,credit_kid text,auth_sig bytea,auth_kid text) RETURNS uuid LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,pg_temp AS $$
DECLARE fields text[]:=ARRAY['mandateId','contractId','partyId','memberId','accountId','credentialVersion','contractStartEpoch','contractEndEpoch','startsEpoch','endsEpoch','ceiling','conditionsVersion'];k text;body text:='FINK-INTEREST-MANDATE-V1';ck bytea;ak bytea;hash bytea;old bytea;id uuid;
BEGIN
 body:=credit_bank_guard.mandate_body(p);
 SELECT secret INTO ck FROM credit_bank_guard.signing_key WHERE key_id=credit_kid AND purpose='CREDIT_APPROVAL' AND enabled;
 SELECT secret INTO ak FROM credit_bank_guard.signing_key WHERE key_id=auth_kid AND purpose='BANK_AUTH' AND enabled;
 hash:=public.digest(convert_to(body,'UTF8'),'sha256');id:=(p->>'mandateId')::uuid;
 IF ck IS NULL OR ak IS NULL OR credit_sig IS NULL OR auth_sig IS NULL OR public.hmac(convert_to(body,'UTF8'),ck,'sha256') IS DISTINCT FROM credit_sig
 OR public.hmac(convert_to('FINK-MANDATE-AUTH-V1|'||encode(hash,'hex'),'UTF8'),ak,'sha256') IS DISTINCT FROM auth_sig THEN RAISE EXCEPTION 'CREDIT_MANDATE_UNTRUSTED';END IF;
 SELECT payload_hash INTO old FROM public.credit_interest_debit_mandate WHERE mandate_id=id;
 IF FOUND THEN
  IF old IS DISTINCT FROM hash THEN RAISE EXCEPTION 'CREDIT_REQUEST_CONFLICT';END IF;
  IF NOT EXISTS(SELECT 1 FROM public.credit_interest_debit_mandate WHERE mandate_id=id AND state='ACTIVE' AND ends_at>clock_timestamp()) THEN RAISE EXCEPTION 'CREDIT_MANDATE_REVOKED_OR_EXPIRED';END IF;
  RETURN id;
 END IF;
 IF p->>'ceiling' !~ '^[0-9]+$' OR (p->>'startsEpoch')::bigint<(p->>'contractStartEpoch')::bigint OR(p->>'endsEpoch')::bigint>(p->>'contractEndEpoch')::bigint OR(p->>'endsEpoch')::bigint<=(p->>'startsEpoch')::bigint
 OR to_timestamp((p->>'endsEpoch')::bigint)<=clock_timestamp() OR NOT EXISTS(SELECT 1 FROM public.account a JOIN public.credit_account_lifecycle s USING(account_id) WHERE a.account_id=(p->>'accountId')::bigint AND a.member_id=(p->>'memberId')::bigint AND s.state='ACTIVE' AND s.credential_version=(p->>'credentialVersion')::uuid) THEN RAISE EXCEPTION 'CREDIT_MANDATE_INVALID';END IF;
 INSERT INTO public.credit_interest_debit_mandate(mandate_id,contract_id,party_id,member_id,account_id,credential_version,starts_at,ends_at,ceiling,conditions_version,payload_hash)
 VALUES(id,(p->>'contractId')::uuid,(p->>'partyId')::uuid,(p->>'memberId')::bigint,(p->>'accountId')::bigint,(p->>'credentialVersion')::uuid,to_timestamp((p->>'startsEpoch')::bigint),to_timestamp((p->>'endsEpoch')::bigint),(p->>'ceiling')::numeric,(p->>'conditionsVersion')::uuid,hash);RETURN id;
END $$;
CREATE FUNCTION public.credit_revoke_mandate(id uuid,sig bytea,kid text) RETURNS void LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,pg_temp AS $$
DECLARE key bytea;BEGIN
 SELECT secret INTO key FROM credit_bank_guard.signing_key WHERE key_id=kid AND purpose='CREDIT_APPROVAL' AND enabled;
 IF key IS NULL OR sig IS NULL OR public.hmac(convert_to('FINK-REVOKE-V1|'||id::text,'UTF8'),key,'sha256') IS DISTINCT FROM sig THEN RAISE EXCEPTION 'CREDIT_MANDATE_UNTRUSTED';END IF;
 UPDATE public.credit_interest_debit_mandate SET state='REVOKED',revoked_at=clock_timestamp() WHERE mandate_id=id AND state='ACTIVE';
END $$;
CREATE FUNCTION public.credit_mandate_valid(op uuid) RETURNS boolean LANGUAGE sql SECURITY DEFINER SET search_path=pg_catalog,pg_temp AS $$
 SELECT EXISTS(SELECT 1 FROM public.credit_funding_authorization a JOIN public.credit_interest_debit_mandate m ON m.mandate_id=(a.payload->>'mandateId')::uuid JOIN public.credit_account_lifecycle s ON s.account_id=m.account_id
 WHERE a.operation_id=op AND a.kind='AUTO_INTEREST' AND m.contract_id=a.contract_id AND m.party_id=a.party_id AND m.member_id=a.member_id AND m.account_id=a.account_id AND m.conditions_version=(a.payload->>'conditionsVersion')::uuid AND m.state='ACTIVE'
 AND clock_timestamp()>=m.starts_at AND clock_timestamp()<m.ends_at AND s.state='ACTIVE' AND s.credential_version=m.credential_version);
$$;
CREATE FUNCTION public.credit_finish_auto(op uuid,credit_tx varchar,debit_tx varchar,cash numeric,borrow numeric,paid_amount numeric,after_balance numeric) RETURNS void LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,pg_temp AS $$
DECLARE a public.credit_funding_authorization%ROWTYPE;ceiling numeric;leg public.ledger%ROWTYPE;tx text;side text;expected numeric;child text;
BEGIN
 SELECT * INTO a FROM public.credit_lock_funding(op);
 SELECT m.ceiling INTO ceiling FROM public.credit_interest_debit_mandate m WHERE mandate_id=(a.payload->>'mandateId')::uuid;
 IF a.kind<>'AUTO_INTEREST' OR cash IS NULL OR borrow IS NULL OR paid_amount IS NULL OR after_balance IS NULL OR least(cash,borrow,paid_amount,after_balance)<0 OR cash<>trunc(cash) OR borrow<>trunc(borrow) OR paid_amount<>trunc(paid_amount)
 OR paid_amount<>cash+borrow OR paid_amount>least(a.amount,ceiling) OR borrow>(a.payload->>'borrowLimit')::numeric
 OR (borrow=0)<>(credit_tx IS NULL) OR(paid_amount=0)<>(debit_tx IS NULL) THEN RAISE EXCEPTION 'CREDIT_AUTO_ALLOCATION_INVALID';END IF;
 IF borrow>0 AND(to_timestamp((a.payload->>'observedEpoch')::bigint)>clock_timestamp() OR clock_timestamp()-to_timestamp((a.payload->>'observedEpoch')::bigint)>=interval '60 seconds') THEN RAISE EXCEPTION 'CREDIT_RESTRICTION_STALE';END IF;
 IF debit_tx IS NOT NULL THEN
  SELECT * INTO leg FROM public.ledger WHERE tx_no=debit_tx;
  IF leg.balance_after IS DISTINCT FROM after_balance THEN RAISE EXCEPTION 'CREDIT_BANK_POSTING_MISMATCH';END IF;
 END IF;
 INSERT INTO public.credit_funding_result VALUES(op,a.request_no,cash,borrow,paid_amount,after_balance,CASE WHEN paid_amount=0 THEN 'NO_FUNDS' ELSE 'SUCCEEDED' END,clock_timestamp());
 FOREACH side IN ARRAY ARRAY['CREDIT','DEBIT'] LOOP
  tx:=CASE WHEN side='CREDIT' THEN credit_tx ELSE debit_tx END;expected:=CASE WHEN side='CREDIT' THEN borrow ELSE paid_amount END;
  IF tx IS NOT NULL THEN
   SELECT * INTO leg FROM public.ledger WHERE tx_no=tx;
   IF leg.tx_no IS NULL OR leg.account_id<>a.account_id OR leg.amount<>expected OR leg.entry_type<>(CASE WHEN side='CREDIT' THEN '입금' ELSE '출금' END)
   OR NOT EXISTS(SELECT 1 FROM public.ledger WHERE tx_no=tx AND xmin::text=pg_current_xact_id()::text) THEN RAISE EXCEPTION 'CREDIT_BANK_POSTING_MISMATCH';END IF;
   child:=(CASE WHEN side='CREDIT' THEN 'CI' ELSE 'CD' END)||substr(encode(public.digest(op::text,'sha256'),'hex'),1,28);
   IF NOT EXISTS(SELECT 1 FROM public.ledger_request_link WHERE request_no=child AND tx_no=tx AND account_id=a.account_id AND member_id=a.member_id) THEN RAISE EXCEPTION 'CREDIT_BANK_LINK_MISMATCH';END IF;
   INSERT INTO public.credit_funding_leg VALUES(op,side,child,tx,expected);
  END IF;
 END LOOP;
END $$;
REVOKE ALL ON public.credit_interest_debit_mandate FROM PUBLIC,fink_ledger_app;
GRANT SELECT ON public.credit_interest_debit_mandate TO fink_ledger_app;
REVOKE ALL ON FUNCTION public.credit_register_mandate(jsonb,bytea,text,bytea,text),public.credit_revoke_mandate(uuid,bytea,text),public.credit_mandate_valid(uuid),public.credit_finish_auto(uuid,varchar,varchar,numeric,numeric,numeric,numeric) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.credit_register_mandate(jsonb,bytea,text,bytea,text),public.credit_revoke_mandate(uuid,bytea,text),public.credit_mandate_valid(uuid),public.credit_finish_auto(uuid,varchar,varchar,numeric,numeric,numeric,numeric) TO fink_ledger_app;
REVOKE ALL ON FUNCTION credit_bank_guard.mandate_body(jsonb) FROM PUBLIC,fink_ledger_app;
REVOKE ALL ON FUNCTION public.credit_check_mandate_source(jsonb,bytea,text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.credit_check_mandate_source(jsonb,bytea,text) TO fink_ledger_app;
CREATE FUNCTION public.credit_read_account_state(p_member bigint,p_account bigint)
RETURNS TABLE(account_id bigint,state text,credential_version uuid,version bigint) LANGUAGE sql SECURITY DEFINER SET search_path=pg_catalog,pg_temp AS $$
 SELECT a.account_id,coalesce(s.state,'UNKNOWN'),s.credential_version,coalesce(s.version,0)
 FROM public.account a LEFT JOIN public.credit_account_lifecycle s USING(account_id)
 WHERE a.account_id=p_account AND a.member_id=p_member AND coalesce((SELECT p.withdrawn FROM public.profile p WHERE p.member_id=a.member_id ORDER BY p.version DESC,p.profile_id DESC LIMIT 1),true)=false;
$$;
REVOKE ALL ON FUNCTION public.credit_read_account_state(bigint,bigint) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.credit_read_account_state(bigint,bigint) TO fink_ledger_app;
-- A separate result key attests only a previously committed, immutable bank result.
-- The app cannot sign arbitrary result JSON or read the key. This is NOT a commit across DBs.
CREATE FUNCTION public.credit_result_proof(op uuid) RETURNS jsonb
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,pg_temp AS $$
DECLARE body text;k record;
BEGIN
 SELECT key_id,secret INTO k FROM credit_bank_guard.signing_key
 WHERE purpose='BANK_RESULT' AND enabled ORDER BY key_id LIMIT 1;
 IF NOT FOUND THEN RAISE EXCEPTION 'CREDIT_RESULT_SIGNING_UNAVAILABLE';END IF;
 SELECT jsonb_build_object('operationId',a.operation_id,'contractId',a.contract_id,'partyId',a.party_id,
  'memberId',a.member_id,'accountId',a.account_id,'requestNo',a.request_no,'kind',a.kind,'amount',a.amount,
  'approvalHash',encode(a.payload_hash,'hex'),'cashUsed',r.cash_used,'borrowed',r.borrowed,'paid',r.paid,
  'balanceAfter',r.balance_after,'status',r.status,'occurredAt',r.committed_at,
  'legs',coalesce((SELECT jsonb_agg(jsonb_build_object('kind',l.kind,'requestNo',l.request_no,'txNo',l.tx_no,'amount',l.amount) ORDER BY l.kind)
    FROM public.credit_funding_leg l WHERE l.operation_id=op),'[]'::jsonb))::text INTO body
 FROM public.credit_funding_authorization a JOIN public.credit_funding_result r USING(operation_id)
 WHERE a.operation_id=op AND r.xmin::text<>pg_current_xact_id()::text;
 IF body IS NULL THEN RETURN NULL;END IF;
 RETURN jsonb_build_object('payload',body,'signatureBase64',encode(public.hmac(convert_to(body,'UTF8'),k.secret,'sha256'),'base64'),'keyId',k.key_id);
END $$;
REVOKE ALL ON FUNCTION public.credit_result_proof(uuid) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.credit_result_proof(uuid) TO fink_ledger_app;
-- A committed authorization is not a committed payment. Distinguish an unexecuted authorization
-- from an execution currently holding the operation lock; neither is a financial success/rejection.
CREATE FUNCTION public.credit_funding_execution_state(op uuid) RETURNS text
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,pg_temp AS $$
BEGIN
 IF NOT pg_try_advisory_xact_lock_shared(hashtextextended(op::text,713)) THEN RETURN 'UNKNOWN';END IF;
 IF EXISTS(SELECT 1 FROM public.credit_funding_result WHERE operation_id=op) THEN RETURN 'SUCCEEDED';END IF;
 IF EXISTS(SELECT 1 FROM public.credit_funding_authorization WHERE operation_id=op) THEN RETURN 'NOT_EXECUTED';END IF;
 RETURN 'NOT_FOUND';
END $$;
REVOKE ALL ON FUNCTION public.credit_funding_execution_state(uuid) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.credit_funding_execution_state(uuid) TO fink_ledger_app;
COMMIT;
