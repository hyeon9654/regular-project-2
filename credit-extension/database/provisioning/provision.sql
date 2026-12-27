-- APPROVAL REQUIRED. psql script for a NEW local PostgreSQL cluster, not an existing service.
-- Do not put this file in Flyway locations. It creates roles and a database.
\set ON_ERROR_STOP on
DO $$ BEGIN
    IF current_database() <> 'postgres' OR current_user <> 'credit_owner' THEN
        RAISE EXCEPTION 'NEW_CREDIT_CLUSTER_OWNER_REQUIRED';
    END IF;
END $$;
CREATE ROLE fink_credit_migrator LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE;
CREATE ROLE fink_credit_app LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE;
\password fink_credit_migrator
\password fink_credit_app
CREATE DATABASE fink_credit_dev OWNER fink_credit_migrator;
\connect fink_credit_dev
REVOKE ALL ON DATABASE fink_credit_dev FROM PUBLIC;
GRANT CONNECT ON DATABASE fink_credit_dev TO fink_credit_migrator, fink_credit_app;
REVOKE CREATE ON SCHEMA public FROM PUBLIC;
CREATE SCHEMA credit AUTHORIZATION fink_credit_migrator;
CREATE SCHEMA credit_guard AUTHORIZATION credit_owner;
CREATE TABLE credit_guard.environment_marker (
    singleton boolean PRIMARY KEY DEFAULT true CHECK (singleton),
    project_code text NOT NULL CHECK (project_code='credit-extension-dev-v1')
);
INSERT INTO credit_guard.environment_marker(singleton,project_code) VALUES(true,'credit-extension-dev-v1');
GRANT USAGE ON SCHEMA credit_guard TO fink_credit_migrator, fink_credit_app;
GRANT SELECT ON credit_guard.environment_marker TO fink_credit_migrator, fink_credit_app;
GRANT USAGE ON SCHEMA credit TO fink_credit_app;
ALTER DEFAULT PRIVILEGES FOR ROLE fink_credit_migrator IN SCHEMA credit
    GRANT SELECT, INSERT, UPDATE ON TABLES TO fink_credit_app;
ALTER DEFAULT PRIVILEGES FOR ROLE fink_credit_migrator IN SCHEMA credit
    GRANT USAGE, SELECT ON SEQUENCES TO fink_credit_app;
