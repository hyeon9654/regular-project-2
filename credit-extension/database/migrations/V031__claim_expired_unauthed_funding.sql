DO $$ BEGIN
 IF current_database()<>'fink_credit_dev' OR current_user<>'fink_credit_migrator' OR inet_server_port()<>15432
 OR host(inet_server_addr())<>'127.0.0.1' OR NOT EXISTS(SELECT 1 FROM credit_guard.environment_marker WHERE singleton AND project_code='credit-extension-dev-v1')
 THEN RAISE EXCEPTION 'CREDIT_DATABASE_IDENTITY_REJECTED';END IF;
END $$;
-- Leasing an expired command does not authorize it. Submission still requires auth_ready,
-- an unexpired command, and the bank's independent PIN delegation and restrictions.
CREATE OR REPLACE FUNCTION credit.claim_live_funding(tok uuid,batch integer) RETURNS SETOF credit.fink_funding_intent
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
BEGIN
 IF tok IS NULL OR batch IS NULL OR batch NOT BETWEEN 1 AND 25 THEN RAISE EXCEPTION 'CREDIT_INVALID_INPUT';END IF;
 UPDATE credit.fink_funding_intent f SET state='REVIEW_REQUIRED',last_error='RETRY_EXHAUSTED'
 WHERE EXISTS(SELECT 1 FROM credit.fink_funding_command c WHERE c.intent_id=f.intent_id
  AND (c.auth_ready OR to_timestamp((c.payload->>'expiresEpoch')::bigint)<=clock_timestamp()))
 AND f.state NOT IN('REVIEW_REQUIRED','RECONCILED')
 AND ((f.state<>'CREDIT_COMMITTED' AND f.attempts>=3) OR(f.state='CREDIT_COMMITTED' AND f.reconcile_attempts>=3))
 AND f.lease_until<=clock_timestamp();
 RETURN QUERY UPDATE credit.fink_funding_intent f SET lease_token=tok,lease_until=clock_timestamp()+interval '30 seconds',
 attempts=CASE WHEN f.state='CREDIT_COMMITTED' THEN f.attempts ELSE f.attempts+1 END,
 reconcile_attempts=CASE WHEN f.state='CREDIT_COMMITTED' THEN f.reconcile_attempts+1 ELSE f.reconcile_attempts END
 WHERE f.intent_id IN(SELECT i.intent_id FROM credit.fink_funding_intent i JOIN credit.fink_funding_command c USING(intent_id)
 WHERE (c.auth_ready OR to_timestamp((c.payload->>'expiresEpoch')::bigint)<=clock_timestamp())
 AND i.state NOT IN('REVIEW_REQUIRED','RECONCILED')
 AND ((i.state='CREDIT_COMMITTED' AND i.reconcile_attempts<3) OR(i.state<>'CREDIT_COMMITTED' AND i.attempts<3))
 AND (i.lease_until IS NULL OR i.lease_until<=clock_timestamp())
 ORDER BY i.created_at,i.intent_id LIMIT batch FOR UPDATE OF i SKIP LOCKED) RETURNING f.*;
END $$;
