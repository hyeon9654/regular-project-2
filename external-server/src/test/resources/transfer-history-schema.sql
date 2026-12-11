-- 신규 격리 DB 전용. 팀 init2.sql의 조회 대상 세 테이블과 제약을 재현한다.
CREATE TABLE public.account (
    account_id bigint PRIMARY KEY, account_no varchar(20) NOT NULL UNIQUE,
    member_id bigint NOT NULL, created_at timestamp NOT NULL
);
CREATE TABLE public.ledger (
    entry_id bigint PRIMARY KEY, tx_no varchar(30) NOT NULL UNIQUE,
    account_id bigint NOT NULL REFERENCES public.account(account_id),
    entry_type varchar(20) NOT NULL CHECK (entry_type IN ('입금','출금','이체입금','이체출금')),
    amount numeric(18,0) NOT NULL CHECK (amount > 0),
    balance_after numeric(18,0) NOT NULL CHECK (balance_after >= 0),
    counterparty_account_no varchar(20), memo varchar(50), occurred_at timestamp NOT NULL,
    created_at timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CHECK ((entry_type IN ('이체입금','이체출금')) = (counterparty_account_no IS NOT NULL))
);
CREATE TABLE public.transfer (
    request_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    request_no varchar(30) NOT NULL UNIQUE, account_id bigint NOT NULL REFERENCES public.account(account_id),
    request_type varchar(10) NOT NULL CHECK (request_type IN ('입금','출금','이체')),
    amount numeric(18,0) NOT NULL CHECK (amount > 0), to_account_no varchar(30),
    status varchar(10) NOT NULL CHECK (status IN ('완료','거절','처리중')),
    result_tx_no varchar(30) REFERENCES public.ledger(tx_no), created_at timestamp NOT NULL,
    processed_at timestamp,
    CHECK ((status IN ('완료','거절')) = (processed_at IS NOT NULL)),
    CHECK (processed_at IS NULL OR processed_at >= created_at),
    CHECK ((request_type = '이체') = (to_account_no IS NOT NULL)),
    CHECK ((status = '완료') = (result_tx_no IS NOT NULL))
);
CREATE UNIQUE INDEX uq_transfer_result ON public.transfer(result_tx_no) WHERE result_tx_no IS NOT NULL;
CREATE INDEX ix_account_member ON public.account(member_id);
CREATE INDEX ix_ledger_account_time ON public.ledger(account_id, occurred_at);
CREATE INDEX ix_transfer_account_time ON public.transfer(account_id, created_at);
CREATE INDEX ix_transfer_account_processed ON public.transfer(account_id, processed_at) WHERE processed_at IS NOT NULL;

-- 테스트 앱의 공통 요청 로그. 조회 역할에 거래 테이블 쓰기 권한을 주지 않는다.
CREATE TABLE public.request_log (
    log_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, request_id varchar(36) NOT NULL UNIQUE,
    source_ip varchar(45), http_method varchar(10) NOT NULL, path varchar(200) NOT NULL,
    status_code integer NOT NULL, time_ms integer NOT NULL, member_id bigint, employee_id bigint,
    created_at timestamp NOT NULL
);
GRANT SELECT ON public.account, public.ledger, public.transfer TO fink_transfer_app;
GRANT INSERT ON public.request_log TO fink_transfer_app;
GRANT SELECT (log_id) ON public.request_log TO fink_transfer_app;
GRANT USAGE ON SEQUENCE public.request_log_log_id_seq TO fink_transfer_app;

INSERT INTO public.account VALUES
    (1, '111-001', 7, '2026-12-01'), (2, '222-002', 8, '2026-12-01'),
    (3, '333-003', 7, '2026-12-09');
INSERT INTO public.ledger VALUES
    (101, 'TX-DEPOSIT', 1, '입금', 100, 100, NULL, '입금 메모', '2026-12-09 10:00', '2026-12-10 11:00'),
    (102, 'TX-WITHDRAW', 1, '출금', 30, 70, NULL, NULL, '2026-12-09 10:01', '2026-12-10 11:00'),
    (103, 'TX-IN', 1, '이체입금', 70, 140, '222-002', NULL, '2026-12-09 10:04', '2026-12-10 11:00'),
    (104, 'TX-OUT', 1, '이체출금', 50, 90, '222-002', NULL, '2026-12-09 10:04', '2026-12-10 11:00'),
    (105, 'TX-OTHER', 2, '이체입금', 50, 50, '111-001', NULL, '2026-12-09 10:04', '2026-12-10 11:00');
INSERT INTO public.transfer
    (request_no, account_id, request_type, amount, to_account_no, status, result_tx_no, created_at, processed_at)
VALUES
    ('RQ-POSTED', 1, '이체', 50, '222-002', '완료', 'TX-OUT', '2026-12-09 10:00', '2026-12-09 10:04:01'),
    ('RQ-PENDING', 1, '이체', 50, '222-002', '처리중', NULL, '2026-12-09 10:04', NULL),
    ('RQ-REJECTED', 1, '출금', 20, NULL, '거절', NULL, '2026-12-09 10:04', '2026-12-09 10:06'),
    ('RQ-DEPOSIT', 1, '입금', 10, NULL, '처리중', NULL, '2026-12-09 10:03', NULL),
    ('RQ-OTHER', 2, '출금', 15, NULL, '처리중', NULL, '2026-12-09 10:05', NULL);
