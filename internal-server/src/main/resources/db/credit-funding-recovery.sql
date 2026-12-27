-- Additive correction for explicitly identified isolated local bank databases only.
BEGIN;
DO $$ BEGIN
 IF current_database() !~ '^fink_bank_isolated_[a-f0-9]{32}$'
 OR host(inet_server_addr())<>'127.0.0.1' OR inet_server_port() IN (5432,15432)
 OR to_regprocedure('public.credit_result_proof(uuid)') IS NULL
 THEN RAISE EXCEPTION 'CREDIT_BANK_DATABASE_REJECTED';END IF;
END $$;

CREATE FUNCTION public.credit_expired_nonexecution_proof(p jsonb,sig bytea,kid text) RETURNS jsonb
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,pg_temp AS $$
DECLARE signing bytea;result_key record;canonical text;hash bytea;prior bytea;op uuid;expiry timestamptz;body text;
BEGIN
 SELECT secret INTO signing FROM credit_bank_guard.signing_key WHERE key_id=kid AND purpose='CREDIT_APPROVAL' AND enabled;
 canonical:=credit_bank_guard.canonical(p);
 IF signing IS NULL OR sig IS NULL OR public.hmac(convert_to(canonical,'UTF8'),signing,'sha256') IS DISTINCT FROM sig
 THEN RAISE EXCEPTION 'CREDIT_APPROVAL_UNTRUSTED';END IF;
 op:=(p->>'operationId')::uuid;hash:=public.digest(convert_to(canonical,'UTF8'),'sha256');
 -- The same operation lock is held by every bank execution until its commit.
 IF NOT pg_try_advisory_xact_lock(hashtextextended(op::text,713)) THEN RETURN NULL;END IF;
 SELECT payload_hash INTO prior FROM public.credit_funding_authorization WHERE operation_id=op;
 IF FOUND AND prior IS DISTINCT FROM hash THEN RAISE EXCEPTION 'CREDIT_REQUEST_CONFLICT';END IF;
 expiry:=to_timestamp((p->>'expiresEpoch')::bigint);
 IF expiry IS NULL OR expiry>clock_timestamp()
 OR EXISTS(SELECT 1 FROM public.credit_funding_result WHERE operation_id=op)
 OR EXISTS(SELECT 1 FROM public.credit_funding_leg WHERE operation_id=op)
 OR EXISTS(SELECT 1 FROM public.credit_account_delegation WHERE operation_id=op AND consumed_tx_no IS NOT NULL)
 THEN RETURN NULL;END IF;
 SELECT key_id,secret INTO result_key FROM credit_bank_guard.signing_key WHERE purpose='BANK_RESULT' AND enabled ORDER BY key_id LIMIT 1;
 IF result_key.secret IS NULL THEN RAISE EXCEPTION 'CREDIT_RESULT_SIGNING_UNAVAILABLE';END IF;
 body:=jsonb_build_object('status','EXPIRED_NOT_EXECUTED','operationId',p->>'operationId','contractId',p->>'contractId',
  'partyId',p->>'partyId','memberId',p->>'memberId','accountId',p->>'accountId','requestNo',p->>'requestNo',
  'kind',p->>'kind','amount',p->>'amount','expiresEpoch',p->>'expiresEpoch','approvalHash',encode(hash,'hex'),
  'checkedAt',clock_timestamp())::text;
 RETURN jsonb_build_object('payload',body,'signatureBase64',encode(public.hmac(convert_to(body,'UTF8'),result_key.secret,'sha256'),'base64'),'keyId',result_key.key_id);
END $$;
REVOKE ALL ON FUNCTION public.credit_expired_nonexecution_proof(jsonb,bytea,text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.credit_expired_nonexecution_proof(jsonb,bytea,text) TO fink_ledger_app;
COMMIT;
