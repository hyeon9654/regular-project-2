BEGIN;

CREATE TABLE IF NOT EXISTS public.ledger_request_link (
    request_no varchar(30) PRIMARY KEY,
    member_id bigint NOT NULL,
    account_id bigint NOT NULL REFERENCES public.account(account_id),
    tx_no varchar(30) NOT NULL UNIQUE REFERENCES public.ledger(tx_no),
    deposit_reference varchar(100) UNIQUE,
    recipient_account_id bigint REFERENCES public.account(account_id),
    recipient_account_no varchar(20),
    recipient_tx_no varchar(30) UNIQUE REFERENCES public.ledger(tx_no),
    sender_account_no varchar(20),
    CHECK (
        (sender_account_no IS NULL AND recipient_account_id IS NULL AND recipient_account_no IS NULL AND recipient_tx_no IS NULL)
        OR (sender_account_no IS NOT NULL AND recipient_account_id IS NOT NULL AND recipient_account_no IS NOT NULL AND recipient_tx_no IS NOT NULL
            AND recipient_account_id <> account_id AND recipient_tx_no <> tx_no AND deposit_reference IS NULL)
    )
);

GRANT SELECT, INSERT ON public.ledger_request_link TO fink_ledger_app;

CREATE TABLE IF NOT EXISTS public.educational_deposit_approval (
    reference_hash bytea PRIMARY KEY CHECK (octet_length(reference_hash) = 32),
    member_id bigint NOT NULL REFERENCES public.member(member_id),
    account_id bigint NOT NULL REFERENCES public.account(account_id),
    amount numeric(18, 0) NOT NULL CHECK (amount > 0),
    issued_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    expires_at timestamptz NOT NULL CHECK (expires_at > issued_at),
    issued_by name NOT NULL DEFAULT session_user
);

REVOKE ALL ON public.educational_deposit_approval FROM PUBLIC, fink_ledger_app;
GRANT SELECT (reference_hash, member_id, account_id, amount, expires_at)
    ON public.educational_deposit_approval TO fink_ledger_app;

COMMIT;
