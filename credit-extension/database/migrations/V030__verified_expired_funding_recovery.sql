DO $$ BEGIN
 IF current_database()<>'fink_credit_dev' OR current_user<>'fink_credit_migrator' OR inet_server_port()<>15432
 OR host(inet_server_addr())<>'127.0.0.1' OR NOT EXISTS(SELECT 1 FROM credit_guard.environment_marker WHERE singleton AND project_code='credit-extension-dev-v1')
 THEN RAISE EXCEPTION 'CREDIT_DATABASE_IDENTITY_REJECTED';END IF;
END $$;
CREATE TABLE credit.fink_nonexecution_receipt(
 intent_id uuid PRIMARY KEY REFERENCES credit.fink_funding_intent,
 payload text NOT NULL,signature bytea NOT NULL,key_id text NOT NULL,recorded_at timestamptz NOT NULL DEFAULT clock_timestamp()
);
REVOKE ALL ON credit.fink_nonexecution_receipt FROM PUBLIC,fink_credit_app;
GRANT SELECT ON credit.fink_nonexecution_receipt TO fink_credit_app;
CREATE FUNCTION credit.reject_expired_live_funding(tok uuid,iid uuid,body text,sig bytea,kid text) RETURNS void
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
DECLARE i credit.fink_funding_intent%ROWTYPE;command credit.fink_funding_command%ROWTYPE;k bytea;p jsonb;field text;
BEGIN
 SELECT * INTO i FROM credit.fink_funding_intent WHERE intent_id=iid;
 PERFORM contract_id FROM credit.loan_contract WHERE contract_id=i.contract_id FOR UPDATE;
 SELECT * INTO i FROM credit.fink_funding_intent WHERE intent_id=iid FOR UPDATE;
 IF tok IS NULL OR i.lease_token IS DISTINCT FROM tok OR i.lease_until IS NULL OR i.lease_until<=clock_timestamp()
 OR i.state NOT IN ('PREPARED','REMOTE_UNKNOWN') OR i.remote_reference IS NOT NULL OR i.local_journal_id IS NOT NULL
 OR EXISTS(SELECT 1 FROM credit.fink_booking WHERE intent_id=iid)
 OR EXISTS(SELECT 1 FROM credit.fink_bank_receipt WHERE intent_id=iid)
 THEN RAISE EXCEPTION 'CREDIT_FUNDING_LEASE_LOST';END IF;
 SELECT * INTO STRICT command FROM credit.fink_funding_command WHERE intent_id=iid;
 SELECT secret INTO k FROM credit_funding_guard.bank_result_key WHERE key_id=kid;
 IF k IS NULL OR body IS NULL OR length(body)>65536 OR sig IS NULL
 OR public.hmac(convert_to(body,'UTF8'),k,'sha256') IS DISTINCT FROM sig
 THEN RAISE EXCEPTION 'CREDIT_BANK_RECEIPT_UNTRUSTED';END IF;
 p:=body::jsonb;
 IF p->>'status' IS DISTINCT FROM 'EXPIRED_NOT_EXECUTED' OR p->>'approvalHash' IS DISTINCT FROM command.canonical_hash
 OR p->>'checkedAt' IS NULL OR (p->>'checkedAt')::timestamptz<to_timestamp((command.payload->>'expiresEpoch')::bigint)
 OR (p->>'checkedAt')::timestamptz>clock_timestamp()+interval '60 seconds'
 THEN RAISE EXCEPTION 'CREDIT_BANK_RECEIPT_UNTRUSTED';END IF;
 FOREACH field IN ARRAY ARRAY['operationId','contractId','partyId','memberId','accountId','requestNo','kind','amount','expiresEpoch'] LOOP
  IF p->>field IS DISTINCT FROM command.payload->>field THEN RAISE EXCEPTION 'CREDIT_BANK_RECEIPT_UNTRUSTED';END IF;
 END LOOP;
 INSERT INTO credit.fink_nonexecution_receipt(intent_id,payload,signature,key_id) VALUES(iid,body,sig,kid);
 PERFORM credit.record_fink_funding(tok,iid,'REVIEW_REQUIRED',NULL,NULL,'REMOTE_REJECTED');
END $$;
REVOKE ALL ON FUNCTION credit.reject_expired_live_funding(uuid,uuid,text,bytea,text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION credit.reject_expired_live_funding(uuid,uuid,text,bytea,text) TO fink_credit_app;
-- Match the actual extension schema without moving it or modifying old migrations.
DO $$ DECLARE s text;definition text;BEGIN
 SELECT n.nspname INTO STRICT s FROM pg_extension e JOIN pg_namespace n ON n.oid=e.extnamespace WHERE e.extname='pgcrypto';
 IF s NOT IN('credit','public') THEN RAISE EXCEPTION 'CREDIT_CRYPTO_SCHEMA_UNSUPPORTED';END IF;
 SELECT pg_get_functiondef('credit.reject_expired_live_funding(uuid,uuid,text,bytea,text)'::regprocedure) INTO definition;
 EXECUTE replace(definition,'public.hmac(',format('%I.hmac(',s));
END $$;
