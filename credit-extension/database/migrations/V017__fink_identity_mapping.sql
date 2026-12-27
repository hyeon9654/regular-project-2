-- DRAFT: not applied. No team DB, demo member, account, or financial data is created here.
DO $$ BEGIN
 IF current_database()<>'fink_credit_dev' OR current_user<>'fink_credit_migrator'
 OR inet_server_port()<>15432 OR host(inet_server_addr())<>'127.0.0.1'
 OR NOT EXISTS(SELECT 1 FROM credit_guard.environment_marker WHERE singleton AND project_code='credit-extension-dev-v1')
 THEN RAISE EXCEPTION 'CREDIT_DATABASE_IDENTITY_REJECTED'; END IF;
END $$;
CREATE TABLE credit.fink_identity(
 identity_id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
 issuer text NOT NULL CHECK(issuer='fink-server1'),
 kind text NOT NULL CHECK(kind IN ('CUSTOMER','STAFF')),
 subject bigint NOT NULL CHECK(subject>0),
 created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
 UNIQUE(issuer,kind,subject)
);
CREATE FUNCTION credit.resolve_fink_identity(k text,s bigint) RETURNS uuid
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
DECLARE identity uuid;
BEGIN
 IF k IS NULL OR k NOT IN ('CUSTOMER','STAFF') OR s IS NULL OR s<=0 THEN RAISE EXCEPTION 'CREDIT_INVALID_IDENTITY'; END IF;
 -- Concurrent first calls wait on the same unique key; avoid an UPDATE grant and identity replacement.
 INSERT INTO credit.fink_identity(issuer,kind,subject) VALUES('fink-server1',k,s) ON CONFLICT(issuer,kind,subject) DO NOTHING;
 SELECT identity_id INTO STRICT identity FROM credit.fink_identity WHERE issuer='fink-server1' AND kind=k AND subject=s;
 RETURN identity;
END $$;
REVOKE ALL ON credit.fink_identity FROM PUBLIC,fink_credit_app;
REVOKE ALL ON FUNCTION credit.resolve_fink_identity(text,bigint) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION credit.resolve_fink_identity(text,bigint) TO fink_credit_app;
