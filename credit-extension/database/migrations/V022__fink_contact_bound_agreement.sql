-- Genuine contact proof only. Existing V001-V021 and actual contract activation guards remain intact.
DO $$ BEGIN
 IF current_database()<>'fink_credit_dev' OR current_user<>'fink_credit_migrator'
 OR inet_server_port()<>15432 OR host(inet_server_addr())<>'127.0.0.1'
 OR NOT EXISTS(SELECT 1 FROM credit_guard.environment_marker WHERE singleton AND project_code='credit-extension-dev-v1')
 THEN RAISE EXCEPTION 'CREDIT_DATABASE_IDENTITY_REJECTED';END IF;
END $$;
ALTER TABLE credit.fink_otp ADD COLUMN contact_version text CHECK(contact_version ~ '^[a-f0-9]{64}$');
CREATE FUNCTION credit.fink_bind_otp_contact(actor uuid,challenge uuid,contact text,expires timestamptz) RETURNS void
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
BEGIN
 IF expires IS NULL OR expires<=clock_timestamp() OR expires>clock_timestamp()+interval '30 seconds' OR contact IS NULL OR contact !~ '^[a-f0-9]{64}$' THEN RAISE EXCEPTION 'CREDIT_FORBIDDEN';END IF;
 UPDATE credit.fink_otp SET contact_version=contact WHERE challenge_id=challenge AND identity_id=actor AND delivery_state='PENDING' AND verified_at IS NULL AND expires_at>clock_timestamp() AND contact_version IS NULL;
 IF NOT FOUND THEN RAISE EXCEPTION 'CREDIT_OTP_CONTACT_IMMUTABLE';END IF;
END $$;
REVOKE ALL ON FUNCTION credit.fink_bind_otp_contact(uuid,uuid,text,timestamptz) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION credit.fink_bind_otp_contact(uuid,uuid,text,timestamptz) TO fink_credit_app;
GRANT SELECT(contact_version) ON credit.fink_otp TO fink_credit_app;
