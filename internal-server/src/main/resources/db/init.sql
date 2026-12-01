---------------------------------------------------------------
-- !!!작업전 확인해주세요!!! 로컬(개발)용 입니다.
-- 1. 본인(로컬) application.properties 없으면 생성, application.properties.example 복붙
-- spring.datasource.url=jdbc:postgresql://localhost:5432/DB명 -> postgre에서 create database할때 정한 이름!!
-- spring.datasource.driver-class-name=org.postgresql.Driver
-- spring.datasource.username=설정한_계정이름                   -> postgre에서 CREATE USER뒤에 적은 이름입니다.
-- spring.datasource.password=비밀번호                          -> postgre CREATE USER ~~ WITH PASSWORD '~여기~' 에 적은 비번!!
-- spring.jpa.hibernate.ddl-auto=none
-- 위와 같은지 확인한다.

-- 2. pgAdmin에서 해당 DB에 Query Tool 열어 아래코드 전체 복붙후 실행합니다.

-- 3. 아래 sql문 실행하면 생성되는 데이터는 ~
-- member: 10,000행
-- profile: 12,000행
-- account: 10,000행
-- ledger: 총 60,000행  - 초기 입금 10,000행
-- 일반 입출금 30,000행
-- 이체 10,000건의 출금·입금 행 20,000행
-- restriction: 10,000행 입니다. (동결 6,000건 + 해제 4,000건)
-- 이름, 주소, 전화번호 등 은 랜덤으로 조합되어 들어갑니다.
---------------------------------------------------------------
BEGIN;

DROP TABLE IF EXISTS public.restriction;
DROP TABLE IF EXISTS public.ledger;
DROP TABLE IF EXISTS public.account;
DROP TABLE IF EXISTS public.profile;
DROP TABLE IF EXISTS public.member;

-- member 회원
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

INSERT INTO public.member
    (member_no, name, birth_date, created_at, password_hash)
SELECT
    'M-' || LPAD(UPPER(TO_HEX(g - 1)), 6, '0'),
    (ARRAY[
        '김', '이', '박', '최', '정', '강', '조', '윤', '장', '임',
        '한', '오', '서', '신', '권', '황', '안', '송', '류', '전',
        '홍', '고', '문', '양', '손', '배', '백', '허', '유', '남'
    ])[1 + ((g - 1) % 30)::INTEGER]
    || (ARRAY[
        '민', '서', '지', '도', '예', '하', '수', '현', '유', '채',
        '시', '주', '은', '재', '다', '정', '태', '가', '나', '우'
    ])[1 + (((g - 1) / 30) % 20)::INTEGER]
    || (ARRAY[
        '준', '윤', '호', '연', '원', '린', '훈', '진', '아', '빈',
        '율', '영', '민', '경', '희', '찬', '혁', '솔', '람', '현'
    ])[1 + (((g - 1) / 600) % 20)::INTEGER],
    DATE '1960-01-01' + ((g * 137) % 16000)::INTEGER,
    TIMESTAMP '2021-01-01 00:00:00'
        + ((g * 37) % 1825)::INTEGER * INTERVAL '1 day'
        + ((g * 1733) % 86400)::INTEGER * INTERVAL '1 second',
    '$2b$12$00000000000000000000000000000000000000000000000000000'
FROM GENERATE_SERIES(1, 10000) AS s(g)
ORDER BY g;

-- 10,000 original profile rows plus 2,000 later revisions.
-- Some latest revisions are marked withdrawn to exercise that status field.
INSERT INTO public.profile
    (member_id, version, phone, email, address, withdrawn, created_at)
SELECT
    m.member_id,
    1,
    '010-' || SUBSTRING(LPAD((30000000 + m.member_id)::TEXT, 8, '0'), 1, 4)
        || '-' || RIGHT(LPAD((30000000 + m.member_id)::TEXT, 8, '0'), 4),
    'member' || LPAD(m.member_id::TEXT, 5, '0') || '@example.com',
    (ARRAY['서울시 마포구 월드컵로', '경기도 성남시 분당구 판교로',
           '부산시 해운대구 센텀중앙로', '인천시 연수구 컨벤시아대로',
           '대전시 유성구 대학로', '광주시 서구 상무중앙로',
           '대구시 수성구 동대구로', '울산시 남구 삼산로'])
        [1 + (m.member_id % 8)::INTEGER]
        || ' ' || (10 + (m.member_id % 990))::TEXT || '길 '
        || (1 + (m.member_id % 200))::TEXT,
    FALSE,
    m.created_at
FROM public.member AS m
UNION ALL
SELECT
    m.member_id,
    2,
    '010-' || SUBSTRING(LPAD((40000000 + m.member_id)::TEXT, 8, '0'), 1, 4)
        || '-' || RIGHT(LPAD((40000000 + m.member_id)::TEXT, 8, '0'), 4),
    'member' || LPAD(m.member_id::TEXT, 5, '0') || '.v2@example.com',
    (ARRAY['서울시 마포구 월드컵로', '경기도 성남시 분당구 판교로',
           '부산시 해운대구 센텀중앙로', '인천시 연수구 컨벤시아대로',
           '대전시 유성구 대학로', '광주시 서구 상무중앙로',
           '대구시 수성구 동대구로', '울산시 남구 삼산로'])
        [1 + (m.member_id % 8)::INTEGER]
        || ' ' || (20 + (m.member_id % 990))::TEXT || '길 '
        || (1 + (m.member_id % 200))::TEXT,
    (m.member_id % 10 = 0),
    m.created_at + (1 + (m.member_id % 90))::INTEGER * INTERVAL '1 day'
FROM public.member AS m
WHERE m.member_id <= 2000;

-- One account per member. All accounts use the 110 bank/account prefix shown
-- in the specification; account numbers are synthetic and unique.
INSERT INTO public.account
    (account_no, member_id, password_hash, created_at)
SELECT
    '110-' || LPAD(((m.member_id * 37) % 1000)::TEXT, 3, '0')
        || '-' || LPAD(m.member_id::TEXT, 6, '0'),
    m.member_id,
    '$2b$12$00000000000000000000000000000000000000000000000000000',
    m.created_at + (1 + (m.member_id % 60))::INTEGER * INTERVAL '1 day'
FROM public.member AS m
ORDER BY m.member_id;

-- Temporary staging tables let the seed generator maintain a real running
-- balance without adding any columns beyond the supplied table design.
CREATE TEMP TABLE seed_account_balance (
    account_id      BIGINT PRIMARY KEY,
    current_balance NUMERIC(18, 0) NOT NULL
) ON COMMIT DROP;

CREATE TEMP TABLE seed_ledger (
    account_id                BIGINT NOT NULL,
    entry_type                VARCHAR(20) NOT NULL,
    amount                    NUMERIC(18, 0) NOT NULL,
    balance_after             NUMERIC(18, 0) NOT NULL,
    counterparty_account_no   VARCHAR(20),
    memo                      VARCHAR(50),
    created_at                TIMESTAMP NOT NULL
) ON COMMIT DROP;

-- Every account gets a starting credit so later balance_after values can be
-- followed from the ledger itself. These are additional to 50,000 activity rows.
INSERT INTO seed_account_balance (account_id, current_balance)
SELECT a.account_id,
       1000000 + ((a.account_id * 7919) % 9000001)
FROM public.account AS a;

INSERT INTO seed_ledger
    (account_id, entry_type, amount, balance_after,
     counterparty_account_no, memo, created_at)
SELECT
    a.account_id,
    '입금',
    b.current_balance,
    b.current_balance,
    NULL,
    '초기 예치금',
    a.created_at + INTERVAL '1 day'
FROM public.account AS a
JOIN seed_account_balance AS b USING (account_id);

-- 30,000 ordinary deposits/withdrawals. Each account receives two credits
-- and one debit; every debit is checked against its immediately preceding balance.
DO $$
DECLARE
    i             INTEGER;
    v_account_id  BIGINT;
    v_occurrence  INTEGER;
    v_amount      NUMERIC(18, 0);
    v_balance     NUMERIC(18, 0);
    v_entry_type  VARCHAR(20);
    v_created_at  TIMESTAMP;
BEGIN
    FOR i IN 1..30000 LOOP
        v_account_id := ((i - 1) % 10000) + 1;
        v_occurrence := ((i - 1) / 10000) + 1;
        v_created_at := TIMESTAMP '2026-10-01 00:00:00'
                        + (i - 1) * INTERVAL '30 seconds';
        v_amount := 20000 + ((i * 7919) % 280000);

        SELECT current_balance
          INTO STRICT v_balance
          FROM seed_account_balance
         WHERE account_id = v_account_id;

        IF v_occurrence = 2 THEN
            IF v_amount > v_balance THEN
                RAISE EXCEPTION 'Seed withdrawal exceeds balance for account %', v_account_id;
            END IF;
            v_entry_type := '출금';
            v_balance := v_balance - v_amount;
        ELSE
            v_entry_type := '입금';
            v_balance := v_balance + v_amount;
        END IF;

        UPDATE seed_account_balance
           SET current_balance = v_balance
         WHERE account_id = v_account_id;

        INSERT INTO seed_ledger
            (account_id, entry_type, amount, balance_after,
             counterparty_account_no, memo, created_at)
        VALUES (
            v_account_id,
            v_entry_type,
            v_amount,
            v_balance,
            NULL,
            CASE WHEN v_entry_type = '출금' THEN 'ATM 출금' ELSE '일반 입금' END,
            v_created_at
        );
    END LOOP;
END;
$$;

-- 10,000 internal transfers, represented by 20,000 ledger rows.
-- Each pair has different unique tx_no values; reciprocal account numbers,
-- equal amounts, and the same timestamp identify the two postings.
DO $$
DECLARE
    i              INTEGER;
    v_from_id      BIGINT;
    v_to_id        BIGINT;
    v_from_no      VARCHAR(20);
    v_to_no        VARCHAR(20);
    v_amount       NUMERIC(18, 0);
    v_from_balance NUMERIC(18, 0);
    v_to_balance   NUMERIC(18, 0);
    v_created_at   TIMESTAMP;
BEGIN
    FOR i IN 1..10000 LOOP
        v_from_id := i;
        v_to_id := ((i - 1 + 499) % 10000) + 1;
        v_amount := 10000 + ((i * 1543) % 90000);
        v_created_at := TIMESTAMP '2026-10-25 00:00:00'
                        + (i - 1) * INTERVAL '30 seconds';

        SELECT current_balance
          INTO STRICT v_from_balance
          FROM seed_account_balance
         WHERE account_id = v_from_id;
        SELECT current_balance
          INTO STRICT v_to_balance
          FROM seed_account_balance
         WHERE account_id = v_to_id;
        SELECT account_no INTO STRICT v_from_no
          FROM public.account WHERE account_id = v_from_id;
        SELECT account_no INTO STRICT v_to_no
          FROM public.account WHERE account_id = v_to_id;

        IF v_from_id = v_to_id THEN
            RAISE EXCEPTION 'Transfer source and destination must differ';
        END IF;
        IF v_amount > v_from_balance THEN
            RAISE EXCEPTION 'Seed transfer exceeds balance for account %', v_from_id;
        END IF;

        v_from_balance := v_from_balance - v_amount;
        v_to_balance := v_to_balance + v_amount;

        UPDATE seed_account_balance
           SET current_balance = v_from_balance
         WHERE account_id = v_from_id;
        UPDATE seed_account_balance
           SET current_balance = v_to_balance
         WHERE account_id = v_to_id;

        INSERT INTO seed_ledger
            (account_id, entry_type, amount, balance_after,
             counterparty_account_no, memo, created_at)
        VALUES
            (v_from_id, '이체출금', v_amount, v_from_balance,
             v_to_no, '110 계좌 이체 출금', v_created_at),
            (v_to_id, '이체입금', v_amount, v_to_balance,
             v_from_no, '110 계좌 이체 입금', v_created_at);
    END LOOP;
END;
$$;

-- Generate a unique, date-scoped TX-YYYYMMDD-XXXXXX number for every ledger
-- row. XXXXXX is hexadecimal, starting at 000000 for each date.
INSERT INTO public.ledger
    (tx_no, account_id, entry_type, amount, balance_after,
     counterparty_account_no, memo, created_at)
SELECT
    'TX-' || TO_CHAR(created_at::DATE, 'YYYYMMDD') || '-'
        || LPAD(UPPER(TO_HEX(daily_no - 1)), 6, '0'),
    account_id,
    entry_type,
    amount,
    balance_after,
    counterparty_account_no,
    memo,
    created_at
FROM (
    SELECT sl.*,
           ROW_NUMBER() OVER (
               PARTITION BY created_at::DATE
               ORDER BY created_at, account_id, entry_type,
                        counterparty_account_no NULLS FIRST, memo
           )::INTEGER AS daily_no
      FROM seed_ledger AS sl
) AS numbered_ledger
ORDER BY created_at, account_id, entry_type;

-- 6,000 freezes. The first 4,000 are later released; the remaining 2,000
-- stay frozen at the end of the sample period.
WITH freeze_source AS (
    SELECT g::INTEGER AS seq,
           1 + (g::INTEGER - 1) AS account_id,
           DATE '2026-11-01' + ((g::INTEGER - 1) % 10) AS freeze_date,
           ROW_NUMBER() OVER (
               PARTITION BY DATE '2026-11-01' + ((g::INTEGER - 1) % 10)
               ORDER BY g
           )::INTEGER AS day_seq
      FROM GENERATE_SERIES(1, 6000) AS s(g)
)
INSERT INTO public.restriction
    (record_no, account_id, action, case_no, releases_id,
     registered_by, approved_by, created_at)
SELECT
    'FR-' || TO_CHAR(freeze_date, 'YYYYMMDD') || '-'
        || LPAD(UPPER(TO_HEX(day_seq - 1)), 4, '0'),
    account_id,
    '동결',
    'CA-' || TO_CHAR(freeze_date, 'YYYYMMDD') || '-'
        || LPAD(UPPER(TO_HEX(seq - 1)), 5, '0'),
    NULL,
    '19' || LPAD(seq::TEXT, 6, '0'),
    '20' || LPAD(seq::TEXT, 6, '0'),
    freeze_date::TIMESTAMP
        + ((seq * 317) % 86400)::INTEGER * INTERVAL '1 second'
FROM freeze_source
ORDER BY seq;

-- Each release refers to its original freeze row. The release record number
-- reuses the freeze number with the specified -R suffix.
INSERT INTO public.restriction
    (record_no, account_id, action, case_no, releases_id,
     registered_by, approved_by, created_at)
SELECT
    f.record_no || '-R',
    f.account_id,
    '해제',
    f.case_no,
    f.restriction_id,
    '19' || LPAD((f.restriction_id + 6000)::TEXT, 6, '0'),
    '20' || LPAD((f.restriction_id + 6000)::TEXT, 6, '0'),
    f.created_at + (1 + (f.restriction_id % 20))::INTEGER * INTERVAL '1 day'
FROM public.restriction AS f
WHERE f.action = '동결'
  AND f.restriction_id <= 4000
ORDER BY f.restriction_id;

-- The application role must be created beforehand on each developer's local
-- PostgreSQL instance. This lets the app connect even when the script itself
-- was run in pgAdmin as the postgres administrator.
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'fink_ledger_app') THEN
        RAISE EXCEPTION
            'Create the local PostgreSQL role fink_ledger_app before running init.sql';
    END IF;
END;
$$;

GRANT USAGE ON SCHEMA public TO fink_ledger_app;
REVOKE ALL PRIVILEGES
    ON public.member, public.profile, public.account, public.ledger, public.restriction
    FROM fink_ledger_app;
GRANT SELECT, INSERT
    ON public.member, public.profile, public.account, public.ledger, public.restriction
    TO fink_ledger_app;
REVOKE ALL PRIVILEGES ON ALL SEQUENCES IN SCHEMA public FROM fink_ledger_app;
GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA public TO fink_ledger_app;
-- Schema changes should be performed by the database owner/migration role,
-- not by the running application.
REVOKE CREATE ON DATABASE fink_ledger FROM fink_ledger_app;
REVOKE CREATE ON SCHEMA public FROM fink_ledger_app;

COMMIT;

-- Quick row-count summary shown after a successful run.
SELECT 'member' AS table_name, COUNT(*)::BIGINT AS row_count FROM public.member
UNION ALL
SELECT 'profile', COUNT(*)::BIGINT FROM public.profile
UNION ALL
SELECT 'account', COUNT(*)::BIGINT FROM public.account
UNION ALL
SELECT 'ledger', COUNT(*)::BIGINT FROM public.ledger
UNION ALL
SELECT 'restriction', COUNT(*)::BIGINT FROM public.restriction
ORDER BY table_name;
