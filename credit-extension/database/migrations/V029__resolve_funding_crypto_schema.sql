-- Correct schema qualification only. Existing migrations and financial rules remain intact.
DO $$ BEGIN
 IF current_database()<>'fink_credit_dev' OR current_user<>'fink_credit_migrator' OR inet_server_port()<>15432
 OR host(inet_server_addr())<>'127.0.0.1' OR NOT EXISTS(SELECT 1 FROM credit_guard.environment_marker WHERE singleton AND project_code='credit-extension-dev-v1')
 THEN RAISE EXCEPTION 'CREDIT_DATABASE_IDENTITY_REJECTED';END IF;
END $$;

DO $$
DECLARE crypto_schema text; routine record; definition text; corrected text; checked integer:=0;
BEGIN
 SELECT n.nspname INTO STRICT crypto_schema
 FROM pg_extension e JOIN pg_namespace n ON n.oid=e.extnamespace WHERE e.extname='pgcrypto';
 IF crypto_schema NOT IN ('credit','public')
 OR to_regprocedure(format('%I.digest(bytea,text)',crypto_schema)) IS NULL
 OR to_regprocedure(format('%I.hmac(bytea,bytea,text)',crypto_schema)) IS NULL
 THEN RAISE EXCEPTION 'CREDIT_CRYPTO_SCHEMA_UNSUPPORTED';END IF;

 FOR routine IN
  SELECT p.oid FROM pg_proc p JOIN pg_namespace n ON n.oid=p.pronamespace
  WHERE n.nspname='credit' AND p.proname IN
   ('accept_fink_bank_receipt','prepare_live_funding','prepare_live_mandate','live_mandate_revocation')
 LOOP
  definition:=pg_get_functiondef(routine.oid);
  corrected:=replace(replace(definition,'public.digest(',format('%I.digest(',crypto_schema)),
    'public.hmac(',format('%I.hmac(',crypto_schema));
  IF corrected IS DISTINCT FROM definition THEN EXECUTE corrected;END IF;
  checked:=checked+1;
 END LOOP;
 IF checked<>4 THEN RAISE EXCEPTION 'CREDIT_FUNDING_ROUTINE_SET_MISMATCH';END IF;
END $$;
