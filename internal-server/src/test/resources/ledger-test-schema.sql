CREATE EXTENSION IF NOT EXISTS pgcrypto;
-- DB2 원장을 재현하는 새 로컬 테스트 클러스터 전용. 팀 init.sql의 테이블 제약과 인덱스를 그대로 사용한다.
DROP TABLE IF EXISTS ledger_request_link, ledger, restriction, account, profile, member;

CREATE TABLE public.member (
    member_id   BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    member_no   VARCHAR(20)  NOT NULL UNIQUE,
    name        VARCHAR(50)  NOT NULL,
    birth_date  DATE         NOT NULL,
    created_at  TIMESTAMP    NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    CONSTRAINT ck_member_birth_date CHECK (birth_date <= created_at::date),
    CONSTRAINT ck_member_no_hex CHECK (member_no ~ '^M-[0-9A-F]{6}$')
);

-- profile 회원 정보 이력
CREATE TABLE public.profile (
    profile_id  BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    member_id   BIGINT       NOT NULL,
    version     INTEGER      NOT NULL,
    phone       VARCHAR(20)  NOT NULL,
    email       VARCHAR(100) NOT NULL,
    address     VARCHAR(200) NOT NULL,
    withdrawn   BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at  TIMESTAMP    NOT NULL,
    CONSTRAINT fk_profile_member
        FOREIGN KEY (member_id) REFERENCES public.member(member_id),
    CONSTRAINT ck_profile_version CHECK (version >= 1),
    CONSTRAINT uq_profile_member_version UNIQUE (member_id, version)
);


-- account 계좌
CREATE TABLE public.account (
    account_id   BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    account_no   VARCHAR(20)  NOT NULL UNIQUE,
    member_id    BIGINT       NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    created_at   TIMESTAMP    NOT NULL,
    CONSTRAINT fk_account_member
        FOREIGN KEY (member_id) REFERENCES public.member(member_id)
);


-- ledger 거래 원장
CREATE TABLE public.ledger (
    entry_id                BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    tx_no                   VARCHAR(30)  NOT NULL UNIQUE,
    account_id              BIGINT       NOT NULL,
    entry_type              VARCHAR(20)  NOT NULL,
    amount                  NUMERIC(18, 0) NOT NULL,
    balance_after           NUMERIC(18, 0) NOT NULL,
    counterparty_account_no VARCHAR(20),
    memo                    VARCHAR(50),
    created_at              TIMESTAMP    NOT NULL,
    CONSTRAINT fk_ledger_account
        FOREIGN KEY (account_id) REFERENCES public.account(account_id),
    CONSTRAINT ck_ledger_entry_type
        CHECK (entry_type IN ('입금', '출금', '이체입금', '이체출금')),
    CONSTRAINT ck_ledger_amount CHECK (amount > 0),
    CONSTRAINT ck_ledger_balance_after CHECK (balance_after >= 0),
    CONSTRAINT ck_ledger_transfer_counterparty CHECK (
        (entry_type IN ('이체입금', '이체출금') AND counterparty_account_no IS NOT NULL)
        OR
        (entry_type IN ('입금', '출금') AND counterparty_account_no IS NULL)
    )
);


-- restriction 동결/해제
CREATE TABLE public.restriction (
    restriction_id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    record_no      VARCHAR(20) NOT NULL UNIQUE,
    account_id     BIGINT      NOT NULL,
    action         VARCHAR(10) NOT NULL,
    case_no        VARCHAR(20),
    releases_id    BIGINT,
    registered_by  VARCHAR(20) NOT NULL,
    approved_by    VARCHAR(20) NOT NULL,
    created_at     TIMESTAMP   NOT NULL,
    CONSTRAINT fk_restriction_account
        FOREIGN KEY (account_id) REFERENCES public.account(account_id),
    CONSTRAINT fk_restriction_release_target
        FOREIGN KEY (releases_id) REFERENCES public.restriction(restriction_id),
    CONSTRAINT ck_restriction_action CHECK (action IN ('동결', '해제')),
    CONSTRAINT ck_restriction_release_target CHECK (
        (action = '동결' AND releases_id IS NULL)
        OR
        (action = '해제' AND releases_id IS NOT NULL)
    ),
    CONSTRAINT ck_restriction_distinct_staff CHECK (registered_by <> approved_by)
);

CREATE INDEX ix_profile_member_created
    ON public.profile (member_id, created_at DESC);
CREATE INDEX ix_account_member
    ON public.account (member_id);
CREATE INDEX ix_ledger_account_created
    ON public.ledger (account_id, created_at DESC);
CREATE INDEX ix_ledger_counterparty
    ON public.ledger (counterparty_account_no)
    WHERE counterparty_account_no IS NOT NULL;
CREATE INDEX ix_restriction_account_created
    ON public.restriction (account_id, created_at DESC);
CREATE UNIQUE INDEX uq_restriction_one_release_per_freeze
    ON public.restriction (releases_id)
    WHERE action = '해제';

GRANT SELECT ON account, restriction, ledger TO fink_ledger_app;
-- Recipient display needs only these public-name columns, never member credentials.
GRANT SELECT (member_id, name) ON member TO fink_ledger_app;
GRANT INSERT ON ledger TO fink_ledger_app;
GRANT USAGE ON SEQUENCE ledger_entry_id_seq TO fink_ledger_app;
GRANT INSERT ON restriction TO fink_ledger_app;
GRANT USAGE ON SEQUENCE restriction_restriction_id_seq TO fink_ledger_app;

INSERT INTO member(member_id, member_no, name, birth_date, created_at, password_hash)
OVERRIDING SYSTEM VALUE VALUES
(7,'M-000007','fixture7','2000-01-01',CURRENT_TIMESTAMP,'fixture'),
(8,'M-000008','fixture8','2000-01-01',CURRENT_TIMESTAMP,'fixture'),
(9,'M-000009','fixture9','2000-01-01',CURRENT_TIMESTAMP,'fixture');
INSERT INTO account(member_id, account_no, password_hash, created_at) VALUES
(7,'110-1000',crypt('1234',gen_salt('bf',10)),CURRENT_TIMESTAMP), (8,'110-2000',crypt('1234',gen_salt('bf',10)),CURRENT_TIMESTAMP),
(9,'110-3000',crypt('1234',gen_salt('bf',10)),CURRENT_TIMESTAMP);
INSERT INTO ledger(tx_no, account_id, entry_type, amount, balance_after, created_at)
VALUES ('TX-opening', 1, '입금', 1000, 1000, CURRENT_TIMESTAMP);
