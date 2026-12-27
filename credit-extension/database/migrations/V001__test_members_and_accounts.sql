-- DRAFT: only the approved, independently provisioned credit database may execute this.
DO $$
BEGIN
    IF current_database() <> 'fink_credit_dev' OR current_user <> 'fink_credit_migrator' THEN
        RAISE EXCEPTION 'CREDIT_DATABASE_IDENTITY_REJECTED';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM credit_guard.environment_marker
                   WHERE singleton = true AND project_code = 'credit-extension-dev-v1') THEN
        RAISE EXCEPTION 'CREDIT_DATABASE_MARKER_REQUIRED';
    END IF;
END $$;

CREATE TABLE credit.test_member (
    member_id uuid PRIMARY KEY,
    external_member_ref varchar(80) UNIQUE,
    display_name varchar(80) NOT NULL,
    is_test boolean NOT NULL DEFAULT true CHECK (is_test),
    created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE credit.customer_account (
    account_id uuid PRIMARY KEY,
    member_id uuid NOT NULL REFERENCES credit.test_member(member_id),
    account_no varchar(40) NOT NULL UNIQUE CHECK (account_no LIKE 'CRTEST-%'),
    account_kind varchar(20) NOT NULL CHECK (account_kind IN ('CASH', 'COUNTERPARTY')),
    status varchar(10) NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'FROZEN', 'CLOSED')),
    currency char(3) NOT NULL DEFAULT 'KRW' CHECK (currency = 'KRW'),
    created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX ix_customer_account_member ON credit.customer_account(member_id);

CREATE TABLE credit.ledger_account (
    ledger_account_id uuid PRIMARY KEY,
    customer_account_id uuid REFERENCES credit.customer_account(account_id),
    code varchar(80) NOT NULL UNIQUE,
    account_class varchar(12) NOT NULL CHECK (account_class IN ('ASSET','LIABILITY','EQUITY','REVENUE','EXPENSE')),
    normal_side varchar(6) NOT NULL CHECK (normal_side IN ('DEBIT','CREDIT')),
    currency char(3) NOT NULL DEFAULT 'KRW' CHECK (currency = 'KRW'),
    created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CHECK ((account_class IN ('ASSET','EXPENSE') AND normal_side='DEBIT')
        OR (account_class IN ('LIABILITY','EQUITY','REVENUE') AND normal_side='CREDIT'))
);
CREATE INDEX ix_ledger_account_customer ON credit.ledger_account(customer_account_id);
