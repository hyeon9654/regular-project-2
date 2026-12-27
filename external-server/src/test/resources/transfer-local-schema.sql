-- 새 격리 DB1 전용. 팀 계좌·원장 사본과 거래 결과 FK를 재현한다.
CREATE TABLE account (
    account_id bigint PRIMARY KEY, account_no varchar(20) NOT NULL UNIQUE,
    member_id bigint NOT NULL, created_at timestamp NOT NULL
);
CREATE TABLE ledger (
    entry_id bigint PRIMARY KEY, tx_no varchar(30) NOT NULL UNIQUE,
    account_id bigint NOT NULL REFERENCES account(account_id),
    entry_type varchar(20) NOT NULL CHECK (entry_type IN ('입금','출금','이체입금','이체출금')),
    amount numeric(18,0) NOT NULL CHECK (amount > 0),
    balance_after numeric(18,0) NOT NULL CHECK (balance_after >= 0),
    counterparty_account_no varchar(20), memo varchar(50), occurred_at timestamp NOT NULL,
    created_at timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CHECK ((entry_type IN ('이체입금','이체출금')) = (counterparty_account_no IS NOT NULL))
);
CREATE TABLE transfer(
    request_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    request_no varchar(30) NOT NULL UNIQUE,
    account_id bigint NOT NULL REFERENCES account,
    request_type varchar(10) NOT NULL CHECK (request_type IN ('입금','출금','이체')),
    amount numeric(18,0) NOT NULL CHECK (amount > 0),
    to_account_no varchar(30),
    status varchar(10) NOT NULL CHECK (status IN ('완료','거절','처리중')),
    result_tx_no varchar(30) REFERENCES ledger(tx_no), created_at timestamp NOT NULL, processed_at timestamp,
    CHECK ((status IN ('완료','거절')) = (processed_at IS NOT NULL)),
    CHECK (processed_at IS NULL OR processed_at >= created_at),
    CHECK ((request_type = '이체') = (to_account_no IS NOT NULL)),
    CHECK ((status = '완료') = (result_tx_no IS NOT NULL))
);
CREATE UNIQUE INDEX uq_transfer_result ON transfer(result_tx_no) WHERE result_tx_no IS NOT NULL;
CREATE TABLE transfer_intent(
    request_no varchar(30) PRIMARY KEY REFERENCES transfer(request_no),
    member_id bigint NOT NULL, deposit_reference varchar(100),
    attempts bigint NOT NULL DEFAULT 1 CHECK (attempts > 0), rejection varchar(40),
    dispatch_stage varchar(20) CHECK (dispatch_stage IN ('NOT_SENT', 'POSSIBLY_SENT')),
    fds_failure varchar(40) CHECK (fds_failure IN ('FDS_PENDING', 'FDS_UNAVAILABLE', 'FDS_HELD')),
    CHECK (fds_failure IS NULL OR dispatch_stage IS NOT DISTINCT FROM 'NOT_SENT')
);
-- 전송 권한 확인에서 읽는 소명 사건과 진행 상태의 최소 사본.
CREATE TABLE incident (
    case_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    request_id bigint NOT NULL REFERENCES transfer(request_id)
);
CREATE TABLE progress (
    event_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    case_id bigint NOT NULL REFERENCES incident(case_id),
    stage varchar(30) NOT NULL, created_at timestamp NOT NULL
);
CREATE TABLE request_log(
    log_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, request_id varchar(36) NOT NULL UNIQUE,
    source_ip varchar(45), http_method varchar(10) NOT NULL, path varchar(200) NOT NULL,
    status_code integer NOT NULL, time_ms integer NOT NULL, member_id bigint, employee_id bigint,
    created_at timestamp NOT NULL
);
GRANT SELECT ON account, ledger, transfer, transfer_intent TO fink_transfer_app;
GRANT SELECT ON incident, progress TO fink_transfer_app;
GRANT INSERT ON account, ledger, transfer, transfer_intent, request_log TO fink_transfer_app;
GRANT SELECT (log_id) ON request_log TO fink_transfer_app;
-- 인증 실패 시 전송 세대 CAS 증가를 위한 격리 테스트 권한. 팀 초기화 SQL/실제 DB는 변경하지 않는다.
GRANT UPDATE (dispatch_stage, fds_failure, rejection, attempts) ON transfer_intent TO fink_transfer_app;
GRANT UPDATE (status, result_tx_no, processed_at) ON transfer TO fink_transfer_app;
GRANT USAGE ON ALL SEQUENCES IN SCHEMA public TO fink_transfer_app;
