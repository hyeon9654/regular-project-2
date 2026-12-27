-- Unapplied development draft. Receipt custody/fencing only; it cannot post a financial journal.
DO $$ BEGIN
 IF current_database()<>'fink_credit_dev' OR current_user<>'fink_credit_migrator'
 OR inet_server_port()<>15432 OR host(inet_server_addr())<>'127.0.0.1'
 OR NOT EXISTS(SELECT 1 FROM credit_guard.environment_marker WHERE singleton AND project_code='credit-extension-dev-v1')
 THEN RAISE EXCEPTION 'CREDIT_DATABASE_IDENTITY_REJECTED';END IF;
END $$;
CREATE EXTENSION IF NOT EXISTS pgcrypto;
CREATE SCHEMA credit_funding_guard;
REVOKE ALL ON SCHEMA credit_funding_guard FROM PUBLIC,fink_credit_app;
-- Provisioning/rotation is an operator action, not an application endpoint. No keys are seeded here.
CREATE TABLE credit_funding_guard.bank_result_key(
 key_id text PRIMARY KEY,secret bytea NOT NULL CHECK(octet_length(secret)>=32)
);
REVOKE ALL ON credit_funding_guard.bank_result_key FROM PUBLIC,fink_credit_app;
CREATE TABLE credit.fink_bank_receipt(
 intent_id uuid PRIMARY KEY REFERENCES credit.fink_funding_intent(intent_id),
 payload text NOT NULL CHECK(octet_length(payload)<=65536),key_id text NOT NULL,
 signature bytea NOT NULL CHECK(octet_length(signature)=32),
 received_at timestamptz NOT NULL DEFAULT clock_timestamp()
);
REVOKE ALL ON credit.fink_bank_receipt FROM PUBLIC,fink_credit_app;
GRANT SELECT ON credit.fink_bank_receipt TO fink_credit_app;
CREATE TRIGGER tr_fink_bank_receipt_immutable BEFORE UPDATE OR DELETE ON credit.fink_bank_receipt
 FOR EACH ROW EXECUTE FUNCTION credit.immutable_workflow_history();
CREATE FUNCTION credit.accept_fink_bank_receipt(tok uuid,iid uuid,body text,sig bytea,kid text)
RETURNS jsonb LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
DECLARE i credit.fink_funding_intent%ROWTYPE;p jsonb;k bytea;old credit.fink_bank_receipt%ROWTYPE;
 member_subject bigint;credit_amount numeric;debit_amount numeric;legs integer;reference text;
BEGIN
 SELECT * INTO i FROM credit.fink_funding_intent WHERE intent_id=iid;
 IF NOT FOUND THEN RAISE EXCEPTION 'CREDIT_FUNDING_LEASE_LOST';END IF;
 -- Same order as record_fink_funding and future Booking: contract -> intent -> receipt.
 PERFORM contract_id FROM credit.loan_contract WHERE contract_id=i.contract_id FOR UPDATE;
 SELECT * INTO i FROM credit.fink_funding_intent WHERE intent_id=iid FOR UPDATE;
 IF tok IS NULL OR i.lease_token IS DISTINCT FROM tok OR i.lease_until IS NULL OR i.lease_until<=clock_timestamp()
 THEN RAISE EXCEPTION 'CREDIT_FUNDING_LEASE_LOST';END IF;
 SELECT secret INTO k FROM credit_funding_guard.bank_result_key WHERE key_id=kid;
 IF k IS NULL OR sig IS NULL OR body IS NULL OR octet_length(body)>65536
 OR public.hmac(convert_to(body,'UTF8'),k,'sha256') IS DISTINCT FROM sig THEN RAISE EXCEPTION 'CREDIT_BANK_RECEIPT_UNTRUSTED';END IF;
 p:=body::jsonb;
 SELECT subject INTO member_subject FROM credit.fink_identity WHERE identity_id=i.identity_id AND kind='CUSTOMER' AND issuer='fink-server1';
 IF p->>'operationId' IS DISTINCT FROM i.intent_id::text OR p->>'contractId' IS DISTINCT FROM i.contract_id::text
 OR p->>'partyId' IS DISTINCT FROM i.identity_id::text OR (p->>'memberId')::bigint IS DISTINCT FROM member_subject
 OR (p->>'accountId')::bigint IS DISTINCT FROM i.external_account_id OR p->>'requestNo' IS DISTINCT FROM i.request_no
 OR p->>'kind' IS DISTINCT FROM (CASE WHEN i.kind='REPAY' THEN 'GENERAL_REPAY' ELSE i.kind END)
 OR (p->>'amount')::numeric IS DISTINCT FROM i.amount OR p->>'status' IS NULL OR p->>'status' NOT IN('SUCCEEDED','NO_FUNDS')
 OR p->>'approvalHash' IS NULL OR p->>'approvalHash' !~ '^[a-f0-9]{64}$'
 OR p->>'occurredAt' IS NULL OR (p->>'occurredAt')::timestamptz>clock_timestamp() OR(p->>'occurredAt')::timestamptz<i.created_at
 OR(i.remote_reference IS NOT NULL AND i.remote_reference<>iid::text)
 OR jsonb_typeof(p->'legs') IS DISTINCT FROM 'array'
 THEN RAISE EXCEPTION 'CREDIT_BANK_RECEIPT_MISMATCH';END IF;
 IF EXISTS(SELECT 1 FROM unnest(ARRAY['cashUsed','borrowed','paid','balanceAfter']) n WHERE p->>n IS NULL OR p->>n !~ '^[0-9]+$')
 OR least((p->>'cashUsed')::numeric,(p->>'borrowed')::numeric,(p->>'paid')::numeric,(p->>'balanceAfter')::numeric)<0
 OR EXISTS(SELECT 1 FROM jsonb_array_elements(p->'legs') l WHERE l->>'kind' NOT IN('CREDIT','DEBIT')
 OR l->>'kind' IS NULL OR l->>'txNo' IS NULL OR length(l->>'txNo') NOT BETWEEN 1 AND 30
 OR l->>'requestNo' IS DISTINCT FROM (CASE WHEN l->>'kind'='CREDIT' THEN 'CI' ELSE 'CD' END)||substr(encode(public.digest(iid::text,'sha256'),'hex'),1,28)
 OR (l->>'amount') IS NULL OR(l->>'amount')::numeric<=0 OR(l->>'amount')::numeric<>trunc((l->>'amount')::numeric))
 THEN RAISE EXCEPTION 'CREDIT_BANK_RECEIPT_MISMATCH';END IF;
 SELECT count(*),coalesce(sum((l->>'amount')::numeric) FILTER(WHERE l->>'kind'='CREDIT'),0),
 coalesce(sum((l->>'amount')::numeric) FILTER(WHERE l->>'kind'='DEBIT'),0) INTO legs,credit_amount,debit_amount FROM jsonb_array_elements(p->'legs') l;
 IF legs<>(CASE WHEN credit_amount>0 THEN 1 ELSE 0 END)+(CASE WHEN debit_amount>0 THEN 1 ELSE 0 END)
 OR (p->>'cashUsed')::numeric<>trunc((p->>'cashUsed')::numeric) OR(p->>'borrowed')::numeric<>trunc((p->>'borrowed')::numeric)
 OR(p->>'paid')::numeric<>trunc((p->>'paid')::numeric) OR(p->>'balanceAfter')::numeric<>trunc((p->>'balanceAfter')::numeric)
 OR credit_amount<>(p->>'borrowed')::numeric OR debit_amount<>(p->>'paid')::numeric
 OR (i.kind='DRAW' AND(credit_amount<>i.amount OR debit_amount<>0 OR(p->>'cashUsed')::numeric<>0 OR p->>'status'<>'SUCCEEDED'))
 OR (i.kind='REPAY' AND(debit_amount<>i.amount OR credit_amount<>0 OR(p->>'cashUsed')::numeric<>i.amount OR p->>'status'<>'SUCCEEDED'))
 THEN RAISE EXCEPTION 'CREDIT_BANK_RECEIPT_MISMATCH';END IF;
 -- Preserve original signed bytes; reserialization is never used to verify an HMAC.
 SELECT * INTO old FROM credit.fink_bank_receipt WHERE intent_id=iid;
 IF FOUND THEN
  IF old.payload::jsonb IS DISTINCT FROM p THEN RAISE EXCEPTION 'CREDIT_BANK_RECEIPT_CONFLICT';END IF;
  RETURN p;
 END IF;
 IF i.state NOT IN('REMOTE_UNKNOWN','REMOTE_CONFIRMED') THEN RAISE EXCEPTION 'CREDIT_FUNDING_TRANSITION_REJECTED';END IF;
 INSERT INTO credit.fink_bank_receipt(intent_id,payload,key_id,signature) VALUES(iid,body,kid,sig);
 reference:=iid::text;
 UPDATE credit.fink_funding_intent SET state='REMOTE_CONFIRMED',remote_reference=coalesce(remote_reference,reference) WHERE intent_id=iid;
 -- No reservation consumption, principal change, success claim or journal creation here.
 RETURN p;
END $$;
REVOKE ALL ON FUNCTION credit.accept_fink_bank_receipt(uuid,uuid,text,bytea,text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION credit.accept_fink_bank_receipt(uuid,uuid,text,bytea,text) TO fink_credit_app;
