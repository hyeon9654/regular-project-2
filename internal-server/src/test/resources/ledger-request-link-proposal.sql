-- DB1 제안 DDL. 승인 전에는 격리 테스트 DB에만 적용한다.
CREATE TABLE ledger_request_link (
    request_no varchar(30) PRIMARY KEY,
    member_id bigint NOT NULL,
    account_id bigint NOT NULL REFERENCES account(account_id),
    tx_no varchar(30) NOT NULL UNIQUE REFERENCES ledger(tx_no),
    deposit_reference varchar(100) UNIQUE,
    recipient_account_id bigint REFERENCES account(account_id),
    recipient_account_no varchar(20),
    recipient_tx_no varchar(30) UNIQUE REFERENCES ledger(tx_no),
    sender_account_no varchar(20),
    CHECK (
        (sender_account_no IS NULL AND recipient_account_id IS NULL AND recipient_account_no IS NULL AND recipient_tx_no IS NULL)
        OR (sender_account_no IS NOT NULL AND recipient_account_id IS NOT NULL AND recipient_account_no IS NOT NULL AND recipient_tx_no IS NOT NULL
            AND recipient_account_id <> account_id AND recipient_tx_no <> tx_no AND deposit_reference IS NULL)
    )
);
GRANT SELECT, INSERT ON ledger_request_link TO fink_ledger_app;
