-- 새 격리 DB1 전용. transfer의 9개 컬럼과 테스트용 요청 소유자·승인 참조.
-- 계좌 사본과 transfer_intent는 이 픽스처가 제공한다. 실제 DB1에 있다고 가정하지 않는다.
CREATE TABLE account(account_id bigint PRIMARY KEY, member_id bigint NOT NULL);
INSERT INTO account VALUES (1,7),(2,8),(3,9);
CREATE TABLE transfer(
    request_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    request_no varchar(30) NOT NULL UNIQUE,
    account_id bigint NOT NULL REFERENCES account,
    request_type varchar(10) NOT NULL CHECK (request_type IN ('입금','출금','이체')),
    amount numeric(18,0) NOT NULL CHECK (amount > 0),
    to_account_no varchar(30), status varchar(10) NOT NULL, result_tx_no varchar(30), created_at timestamp NOT NULL
);
CREATE TABLE transfer_intent(
    request_no varchar(30) PRIMARY KEY REFERENCES transfer(request_no),
    member_id bigint NOT NULL, deposit_reference varchar(100),
    attempts bigint NOT NULL DEFAULT 1 CHECK (attempts > 0), rejection varchar(40)
);
CREATE TABLE request_log(
    log_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, request_id varchar(36) NOT NULL UNIQUE,
    source_ip varchar(45), http_method varchar(10) NOT NULL, path varchar(200) NOT NULL,
    status_code integer NOT NULL, time_ms integer NOT NULL, member_id bigint, employee_id bigint,
    created_at timestamp NOT NULL
);
GRANT SELECT ON account, transfer, transfer_intent TO fink_transfer_app;
GRANT INSERT ON transfer, transfer_intent, request_log TO fink_transfer_app;
GRANT SELECT (log_id) ON request_log TO fink_transfer_app;
GRANT UPDATE (attempts, rejection) ON transfer_intent TO fink_transfer_app;
GRANT UPDATE (status, result_tx_no) ON transfer TO fink_transfer_app;
GRANT USAGE ON ALL SEQUENCES IN SCHEMA public TO fink_transfer_app;
