-- [DB2(내부) : 로컬 개발용 원장 DB 초기화 SQL ]
---------------------------------------------------------------------------------------------------
-- ** 확정 내용 요약 **
-- 1) member, profile, account, ledger, restriction 5개 테이블의 샘플데이터를 생성하는 코드입니다!
-- 2) member 테이블의 member_no, password_hash는 member_uuid, pin_hash로 변경되었습니다. 
-- 3) pin_hash는 pgcrypto로 샘플 PIN의 bcrypt 해시를 계산합니다.
-- 4) 내부 앱 역할에 테이블 조회·추가 권한만을 부여하는 코드가 포함되어 있습니다!
--    ㄴ> postgreSQL(pgAdmin)에서 생성한 내부 계정. 예를들어 저는 fink_ledger_app 입니다.
-- 5) 현재 생성 규칙에 따른 샘플 행 수
-- member: 10,000행
-- profile: 12,000행
-- account: 10,000행
-- ledger: 완료 요청 및 초기 예치금에서 생성합니다. 실행 결과에서 행 수를 확인합니다.
-- restriction: 10,000행 (동결 6,000건, 해제 4,000건)
-- 이름, 주소, 전화번호 등은 고정 규칙으로 생성되어 재실행해도 동일합니다.
----------------------------------------------------------------------------------------------------
------- !!!!!!!아래 내용을 꼭 확인하고 작업!!!!!!!(기존 실행 내용) ----------------
-- 1. PostgreSQL에 fink_ledger DB와 로그인 역할 fink_ledger_app을 미리 생성합니다(이름 변경가능).
-- 2. application.properties에 아래 설정을 적용합니다.
-- spring.datasource.url=jdbc:postgresql://localhost:5432/fink_ledger
-- spring.datasource.driver-class-name=org.postgresql.Driver
-- spring.datasource.username=fink_ledger_app
-- spring.datasource.password=<fink_ledger_app에 설정한 비밀번호>
-- spring.jpa.hibernate.ddl-auto=none

-- 수정 2026.12.04.
---------------------------------------------------------------------------------
BEGIN;
SET LOCAL TIME ZONE 'Asia/Seoul';

-- PIN 해싱에 사용하는 PostgreSQL 확장입니다.
CREATE EXTENSION IF NOT EXISTS pgcrypto;

DROP TABLE IF EXISTS public.restriction;
DROP TABLE IF EXISTS public.ledger;
DROP TABLE IF EXISTS public.account;
DROP TABLE IF EXISTS public.profile;
DROP TABLE IF EXISTS public.member;

-- member 회원
CREATE TABLE public.member (
    member_id   BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    member_uuid UUID         NOT NULL UNIQUE,
    pin_hash    VARCHAR(60)  NOT NULL,
    name        VARCHAR(50)  NOT NULL,
    birth_date  DATE         NOT NULL,
    created_at  TIMESTAMP    NOT NULL,
    CONSTRAINT ck_member_birth_date CHECK (birth_date <= created_at::date),
    CONSTRAINT ck_member_pin_hash_bcrypt CHECK (pin_hash ~ '^[$]2[aby][$](0[4-9]|[12][0-9]|3[01])[$][./A-Za-z0-9]{53}$')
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

-- 회원·계좌·거래 시각 조회와 해제 중복 방지를 위한 인덱스입니다.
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

-- 로컬 샘플을 동일하게 재현하도록 고정 bcrypt 솔트와 비용 값 04를 사용합니다.
-- 실제 PIN을 해싱할 때는 매번 무작위 솔트와 운영 환경에 맞는 비용 값을 사용합니다.
INSERT INTO public.member
    (member_uuid, pin_hash, name, birth_date, created_at)
SELECT
    ('f1000000-0000-0000-0000-' || LPAD(TO_HEX(g), 12, '0'))::UUID,
    crypt((100000 + ((g * 7919) % 900000))::TEXT,
          '$2a$04$' || LPAD(TO_HEX(g), 21, '.') || '.'),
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
        + ((g * 1733) % 86400)::INTEGER * INTERVAL '1 second'
FROM GENERATE_SERIES(1, 10000) AS s(g)
ORDER BY g;

-- 초기 프로필 10,000행과 변경 이력 2,000행을 생성합니다.
-- 상태 확인을 위해 일부 최신 프로필을 탈퇴 상태로 표시합니다.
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

-- 회원마다 계좌 하나를 생성하고, 모든 계좌번호는 110으로 시작합니다.
-- 샘플 계좌번호는 서로 중복되지 않습니다.
-- 신규 계좌 시나리오를 위해 1%는 5월에 개설하고, 나머지는 기존 개설일 규칙을 따릅니다.
INSERT INTO public.account
    (account_no, member_id, password_hash, created_at)
SELECT
    '110-' || LPAD(((m.member_id * 37) % 1000)::TEXT, 3, '0')
        || '-' || LPAD(m.member_id::TEXT, 6, '0'),
    m.member_id,
    '$2b$12$00000000000000000000000000000000000000000000000000000',
    CASE WHEN m.member_id % 100 = 0
         THEN TIMESTAMP '2026-05-20 09:00:00' + (m.member_id / 100 % 5) * INTERVAL '1 day'
         ELSE m.created_at + (1 + (m.member_id % 60))::INTEGER * INTERVAL '1 day' END
FROM public.member AS m
ORDER BY m.member_id;

-- 공통 FDS 샘플 생성 시작
-- 두 초기화 파일에서 이 공통 블록을 동일하게 유지합니다.
-- 외부 스크립트는 원본 계좌를 읽은 뒤 이 블록을 실행합니다.
CREATE TEMP TABLE seed_period ON COMMIT DROP AS
SELECT * FROM (VALUES
    ('train', TIMESTAMP '2026-06-01', TIMESTAMP '2026-09-01', 23100, 210000, 21000),
    ('validation', TIMESTAMP '2026-09-01', TIMESTAMP '2026-10-16', 4500, 45000, 450),
    ('test', TIMESTAMP '2026-10-16', TIMESTAMP '2026-12-01', 4500, 45000, 450)
) AS p(split, starts_at, ends_at, blocks, expected_requests, expected_anomalies);

CREATE TEMP TABLE seed_account ON COMMIT DROP AS
SELECT a.account_id, a.account_no, a.created_at,
       ROW_NUMBER() OVER (ORDER BY a.account_id)::INTEGER AS slot
FROM public.account AS a;
CREATE UNIQUE INDEX ON seed_account (slot);

CREATE TEMP TABLE seed_blocks ON COMMIT DROP AS
SELECT p.split, p.ends_at, b.block_no, a.account_id, a.slot,
       label.anomaly,
       CASE WHEN label.anomaly THEN 1 + (label.anomaly_ordinal - 1 + shift.n) % 10
            WHEN (b.block_no / 17 + shift.n) % 3 <> 0 THEN 0
            ELSE 1 + (b.block_no / 11 + shift.n) % 10 END AS scenario,
       p.starts_at + INTERVAL '7 days' +
           (p.ends_at - p.starts_at - INTERVAL '7 days 1 minute')
                * ((b.block_no - 1)::DOUBLE PRECISION / (p.blocks - 1)) AS anchor_at
FROM seed_period AS p
CROSS JOIN LATERAL GENERATE_SERIES(1, p.blocks) AS b(block_no)
CROSS JOIN LATERAL (VALUES (CASE p.split WHEN 'train' THEN 0 WHEN 'validation' THEN 3 ELSE 7 END)) AS shift(n)
JOIN seed_account AS a ON a.slot = 1 + ((b.block_no - 1) * 7919 + shift.n * 601) % 10000
CROSS JOIN LATERAL (VALUES (
    CASE WHEN p.split = 'train' THEN b.block_no % 11 <> 0 ELSE b.block_no % 10 = 0 END,
    CASE WHEN p.split = 'train' THEN b.block_no - b.block_no / 11 ELSE b.block_no / 10 END
)) AS label(anomaly, anomaly_ordinal);

CREATE TEMP TABLE seed_planned ON COMMIT DROP AS
WITH warmup AS (
    SELECT 'warmup'::TEXT AS split, a.slot AS block_no, n AS step, a.account_id,
           CASE n % 3 WHEN 0 THEN '입금' WHEN 1 THEN '출금' ELSE '이체' END AS request_type,
           22000 + (a.slot * 211 + n * 7307) % 105000 AS amount,
           CASE WHEN n % 3 = 2 THEN 1 + (a.slot - 1 + CASE WHEN a.slot % 100 = 1 THEN 500 ELSE 499 END) % 10000 END AS recipient_slot,
           DATE_TRUNC('day', GREATEST(a.created_at + (1 + (n - 1) * 2) * INTERVAL '1 day',
               TIMESTAMP '2026-03-02' + ((n - 1) * 15 + a.slot % 8) * INTERVAL '1 day'))
               + CASE WHEN a.slot % 13 = 0 THEN INTERVAL '02:00'
                      ELSE INTERVAL '09:00' + (a.slot % 9) * INTERVAL '1 hour' END
               + (a.slot % 3600) * INTERVAL '1 second' AS requested_at,
           FALSE AS anomaly, 0 AS scenario, FALSE AS reject, FALSE AS pending
    FROM seed_account AS a
    CROSS JOIN LATERAL GENERATE_SERIES(1, CASE WHEN a.slot % 100 = 0 THEN 2 ELSE 6 END) AS w(n)
), evaluation AS (
    SELECT b.split, b.block_no, n, b.account_id,
           CASE
               WHEN b.scenario = 7 AND n = 9 THEN '입금'
               WHEN b.scenario = 5 AND n >= 3 THEN '이체'
               WHEN b.scenario = 9 AND n >= 6 THEN '이체'
               WHEN n = 10 AND b.scenario IN (1, 6, 7) THEN '이체'
               WHEN b.scenario = 2 AND n >= 5 THEN '출금'
               WHEN n = 10 AND b.scenario IN (3, 4, 8, 10) THEN '출금'
               WHEN (b.slot + n) % 3 = 0 THEN '입금'
               WHEN (b.slot + n) % 3 = 1 THEN '출금' ELSE '이체'
           END AS request_type,
           CASE
               WHEN b.scenario = 1 AND n = 10 THEN 10000000 + ((b.block_no / 10) % 3 - 1) * 250000
               WHEN b.scenario = 2 AND n = 10 THEN 1000000 + (b.block_no % 7) * 10000
               WHEN b.scenario = 5 AND n >= 3 THEN 625000 + ((b.block_no / 10) % 3 - 1) * 25000
               WHEN b.scenario = 6 AND n = 10 THEN 3000000 + ((b.block_no / 10) % 3 - 1) * 50000
               WHEN b.scenario = 7 AND n = 9 THEN 2500000 + (b.block_no % 10) * 10000
               WHEN b.scenario = 7 AND n = 10 THEN 2000000 + (b.block_no % 10) * 8000
                   + ((b.block_no / 100) % 3 - 1) * 10000
               WHEN b.scenario = 9 AND n >= 6 THEN 1000000 + (b.block_no % 6) * 25000
               WHEN b.scenario = 10 AND n = 10 THEN 735000 + (b.block_no % 19) * 2000
               ELSE 18000 + (b.slot * 127 + n * 7919 + b.block_no % 4001) % 112000
           END AS amount,
           1 + (b.slot - 1 + CASE
               WHEN n = 10 AND b.scenario IN (1, 6, 7) THEN 1300 + b.block_no % 700
               WHEN b.scenario = 5 AND n >= 3 THEN 499
               WHEN b.scenario = 9 AND n >= 6 THEN 2000 + n + b.block_no % 70
               ELSE (ARRAY[499, 853, 499, 703])[1 + n % 4]
           END) % 10000 AS recipient_slot,
           clock.anchor_at - CASE
               WHEN n = 10 THEN INTERVAL '0'
               WHEN b.scenario = 2 AND n >= 5 THEN (10 - n) * INTERVAL '1 day'
               WHEN b.scenario = 3 AND n < 10 THEN (1 + (10 - n) / 2) * INTERVAL '1 day' + (8 + n % 2) * INTERVAL '1 hour'
               WHEN b.scenario = 4 AND n >= 6 THEN (10 - n) * INTERVAL '11 minutes'
               WHEN b.scenario = 5 AND n >= 3 THEN (10 - n) * INTERVAL '37 minutes'
               WHEN b.scenario = 7 AND n = 9 THEN (15 + (b.block_no / 10) % 3) * INTERVAL '1 minute'
               WHEN b.scenario = 8 AND n >= 7 THEN (10 - n) * INTERVAL '14 minutes'
               WHEN b.scenario = 9 AND n >= 6 THEN (10 - n) * INTERVAL '68 minutes'
               ELSE (10 - n) * INTERVAL '9 hours'
           END AS requested_at,
           b.anomaly AND n = 10 AS anomaly, b.scenario,
           (b.scenario = 8 AND n BETWEEN 7 AND 9)
               OR (n = 10 AND b.block_no % 17 = 0)
               OR (n < 10 AND b.scenario <> 2 AND (b.block_no * 11 + n) % 97 = 0) AS reject,
           b.split = 'test' AND b.block_no = 4500 AND n = 10
               OR b.split = 'test' AND b.block_no >= 4485 AND n = 10 AND b.block_no % 10 <> 0 AS pending
    FROM seed_blocks AS b
    CROSS JOIN GENERATE_SERIES(1, 10) AS step(n)
    CROSS JOIN LATERAL (
        SELECT CASE
            WHEN b.split = 'test' AND b.block_no >= 4485 AND
                 (b.block_no = 4500 OR b.block_no % 10 <> 0)
                THEN b.ends_at - (4501 - b.block_no) * INTERVAL '3 minutes'
            WHEN b.scenario = 3 AND b.anchor_at < b.ends_at - INTERVAL '1 day'
                THEN DATE_TRUNC('day', b.anchor_at) + (1 + (b.block_no / 10) % 5) * INTERVAL '1 hour'
                    + (b.slot % 3500) * INTERVAL '1 second'
            ELSE b.anchor_at
        END AS anchor_at
    ) AS clock
    -- 학습 구간은 요청 9건으로 이루어진 이상거래 포함 묶음 21,000개와 요청 10건으로 이루어진 정상 묶음 2,100개로 구성합니다.
    WHERE NOT (b.split = 'train' AND b.anomaly AND n = 1)
), requests AS (
    SELECT * FROM warmup UNION ALL SELECT * FROM evaluation
)
SELECT r.split, r.block_no, r.step, r.account_id,
       r.request_type, r.amount::BIGINT AS amount,
       CASE WHEN r.request_type = '이체' THEN a.account_id END AS recipient_id,
       CASE WHEN r.request_type = '이체' THEN a.account_no END AS to_account_no,
       r.requested_at AS created_at,
       CASE WHEN r.pending THEN NULL ELSE r.requested_at +
           CASE WHEN r.scenario = 7 AND r.step = 9 THEN INTERVAL '60 seconds'
                WHEN r.scenario IN (4, 8) AND r.step = 6 AND r.block_no % 7 = 0 THEN INTERVAL '40 minutes'
                ELSE (4 + (r.block_no * 19 + r.step * 29) % 54) * INTERVAL '1 second' END END AS processed_at,
       r.anomaly, r.scenario, r.reject, r.pending,
       CASE WHEN r.request_type = '입금' THEN (ARRAY['급여', '정산', '현금 입금'])[1 + r.block_no % 3]
            WHEN r.request_type = '출금' THEN (ARRAY['ATM 출금', '생활비', '용돈'])[1 + r.block_no % 3]
            ELSE (ARRAY['공과금', '가족 송금', '회비', '물품 대금'])[1 + r.block_no % 4] END AS memo
FROM requests AS r
LEFT JOIN seed_account AS a ON a.slot = r.recipient_slot;

-- 사건번호는 가상 시나리오의 이상거래 라벨에 따라 부여하며, 룰 충족 여부는 별도로 계산합니다.
CREATE TEMP TABLE seed_cases ON COMMIT DROP AS
WITH detected AS (
    SELECT p.*, created_at + INTERVAL '30 seconds' AS detected_at,
           ROW_NUMBER() OVER (ORDER BY created_at, split COLLATE "C", block_no, step) AS case_sequence
    FROM seed_planned AS p
    WHERE anomaly
)
SELECT split, block_no, step, account_id, detected_at, scenario,
       'CA-' || TO_CHAR(detected_at, 'YYYYMMDD') || '-'
           || LPAD(UPPER(TO_HEX(case_sequence - 1)), 5, '0') AS case_no
FROM detected;
CREATE UNIQUE INDEX ON seed_cases (split, block_no, step);

CREATE TEMP TABLE seed_freezes ON COMMIT DROP AS
WITH per_account AS (
    SELECT DISTINCT ON (account_id) c.*
    FROM seed_cases AS c
    ORDER BY account_id, detected_at, case_no
), ranked AS (
    SELECT c.*, ROW_NUMBER() OVER (ORDER BY MD5('freeze:' || case_no) COLLATE "C", case_no) AS seq
    FROM per_account AS c
), timing AS (
    SELECT r.*, detected_at + INTERVAL '10 minutes' AS freeze_at
    FROM ranked AS r WHERE seq <= 6000
)
SELECT account_id, case_no, seq, freeze_at,
       CASE WHEN seq <= 4000 THEN freeze_at + (1 + seq % 8) * INTERVAL '1 hour' END AS release_at,
       'FR-' || TO_CHAR(freeze_at, 'YYYYMMDD') || '-' ||
           LPAD(UPPER(TO_HEX(ROW_NUMBER() OVER (
               PARTITION BY freeze_at::DATE ORDER BY freeze_at, seq
           ) - 1)), 4, '0') AS record_no
FROM timing;
CREATE UNIQUE INDEX ON seed_freezes (account_id);

CREATE TEMP TABLE seed_requests ON COMMIT DROP AS
SELECT p.*,
       CASE WHEN p.pending THEN '처리중'
            WHEN p.reject OR (p.request_type <> '입금' AND f.account_id IS NOT NULL) THEN '거절'
            ELSE '완료' END AS status,
       'RQ-' || TO_CHAR(p.created_at, 'YYYYMMDD') || '-' ||
           LPAD(UPPER(TO_HEX(ROW_NUMBER() OVER (
               PARTITION BY p.created_at::DATE
               ORDER BY p.created_at, p.split COLLATE "C", p.block_no, p.step
           ) - 1)), 6, '0') AS request_no
FROM seed_planned AS p
LEFT JOIN seed_freezes AS f ON f.account_id = p.account_id
    AND p.processed_at >= f.freeze_at AND (p.processed_at < f.release_at OR f.release_at IS NULL);
CREATE UNIQUE INDEX ON seed_requests (split, block_no, step);

-- 초기 예치금은 계좌 정보로 결정하며 이후 거래 결과를 참조하지 않습니다.
-- 샘플 원장은 processed_at을 분개 시각으로 사용합니다. 운영에서는 응답 수신 시각이 다를 수 있습니다.
CREATE TEMP TABLE seed_postings ON COMMIT DROP AS
WITH postings AS (
    SELECT a.account_id, '입금'::TEXT AS entry_type,
           80000000 + (a.slot * 7919) % 20000000 AS amount,
           NULL::VARCHAR(20) AS counterparty, '초기 예치금'::TEXT AS memo,
           a.created_at AS occurred_at, ('O:' || a.account_id)::TEXT AS stable_key,
           NULL::TEXT AS request_no
    FROM seed_account AS a
    UNION ALL
    SELECT r.account_id, CASE WHEN r.request_type = '이체' THEN '이체출금' ELSE r.request_type END,
           r.amount, r.to_account_no, r.memo, r.processed_at, r.request_no || ':O', r.request_no
    FROM seed_requests AS r WHERE r.status = '완료'
    UNION ALL
    SELECT r.recipient_id, '이체입금', r.amount, a.account_no, r.memo, r.processed_at,
           r.request_no || ':I', NULL
    FROM seed_requests AS r
    JOIN seed_account AS a ON a.account_id = r.account_id
    WHERE r.status = '완료' AND r.request_type = '이체'
), numbered AS (
    SELECT p.*,
           ROW_NUMBER() OVER (ORDER BY occurred_at, stable_key COLLATE "C") AS expected_entry_id,
           ROW_NUMBER() OVER (
               PARTITION BY occurred_at::DATE ORDER BY occurred_at, stable_key COLLATE "C"
           ) - 1 AS daily_no
    FROM postings AS p
)
SELECT expected_entry_id, account_id, entry_type, amount, counterparty, memo, occurred_at, request_no,
       'TX-' || TO_CHAR(occurred_at, 'YYYYMMDD') || '-' || LPAD(UPPER(TO_HEX(daily_no)), 6, '0') AS tx_no,
       SUM(CASE WHEN entry_type IN ('입금', '이체입금') THEN amount ELSE -amount END) OVER (
           PARTITION BY account_id ORDER BY expected_entry_id ROWS UNBOUNDED PRECEDING
       ) AS balance_after
FROM numbered;
CREATE UNIQUE INDEX ON seed_postings (request_no) WHERE request_no IS NOT NULL;

DO $$
BEGIN
    IF (SELECT COUNT(*) FROM seed_account) <> 10000
       OR (SELECT COUNT(*) FROM seed_cases) <> 21900
       OR (SELECT COUNT(*) FROM seed_freezes) <> 6000
       OR (SELECT COUNT(release_at) FROM seed_freezes) <> 4000
       OR (SELECT COUNT(*) FROM seed_requests WHERE split <> 'warmup') <> 300000 THEN
        RAISE EXCEPTION 'Unexpected FDS fixture counts';
    END IF;
    IF EXISTS (
        SELECT 1
        FROM seed_requests AS r
        JOIN seed_account AS a USING (account_id)
        LEFT JOIN seed_account AS recipient ON recipient.account_id = r.recipient_id
        LEFT JOIN seed_period AS p USING (split)
        WHERE r.created_at < a.created_at
           OR (r.request_type = '이체' AND (recipient.account_id IS NULL
               OR recipient.account_id = r.account_id OR r.created_at < recipient.created_at))
           OR r.processed_at < r.created_at OR r.processed_at >= TIMESTAMP '2026-12-01'
           OR (r.split = 'warmup' AND (r.created_at < TIMESTAMP '2026-03-01' OR r.created_at >= TIMESTAMP '2026-06-01'))
           OR (r.split <> 'warmup' AND (r.created_at < p.starts_at OR r.created_at >= p.ends_at))
    ) OR EXISTS (SELECT 1 FROM seed_postings WHERE amount <= 0 OR balance_after < 0) THEN
        RAISE EXCEPTION 'Invalid FDS fixture time, account, or balance';
    END IF;
END;
$$;
-- 공통 FDS 샘플 생성 끝

INSERT INTO public.ledger
    (tx_no, account_id, entry_type, amount, balance_after, counterparty_account_no, memo, created_at)
SELECT tx_no, account_id, entry_type, amount, balance_after, counterparty, memo, occurred_at
FROM seed_postings
ORDER BY expected_entry_id;

INSERT INTO public.restriction
    (record_no, account_id, action, case_no, releases_id, registered_by, approved_by, created_at)
SELECT record_no, account_id, '동결', case_no, NULL,
       '19' || LPAD(seq::TEXT, 6, '0'), '20' || LPAD(seq::TEXT, 6, '0'), freeze_at
FROM seed_freezes
ORDER BY seq;

INSERT INTO public.restriction
    (record_no, account_id, action, case_no, releases_id, registered_by, approved_by, created_at)
SELECT r.record_no || '-R', r.account_id, '해제', r.case_no, r.restriction_id,
       '19' || LPAD((f.seq + 6000)::TEXT, 6, '0'),
       '20' || LPAD((f.seq + 6000)::TEXT, 6, '0'), f.release_at
FROM seed_freezes AS f
JOIN public.restriction AS r USING (record_no)
WHERE f.release_at IS NOT NULL
ORDER BY f.seq;

DO $$
BEGIN
    -- 적재 결과를 공통 시나리오와 대조합니다. 위반 시 예외로 초기화를 중단합니다.
    IF (SELECT COUNT(*) FROM public.member) <> 10000
       OR (SELECT COUNT(*) FROM public.profile) <> 12000
       OR (SELECT COUNT(*) FROM public.ledger) <> (SELECT COUNT(*) FROM seed_postings)
       OR (SELECT COUNT(*) FROM public.restriction) <> 10000 THEN
        RAISE EXCEPTION 'Original fixture row counts do not match the scenario';
    END IF;
    IF EXISTS (
        SELECT 1 FROM seed_postings AS p
        LEFT JOIN public.ledger AS l ON l.entry_id = p.expected_entry_id
        WHERE l.tx_no IS DISTINCT FROM p.tx_no OR l.balance_after IS DISTINCT FROM p.balance_after
           OR l.amount IS DISTINCT FROM p.amount OR l.account_id IS DISTINCT FROM p.account_id
           OR l.entry_type IS DISTINCT FROM p.entry_type
           OR l.counterparty_account_no IS DISTINCT FROM p.counterparty
           OR l.created_at IS DISTINCT FROM p.occurred_at OR l.memo IS DISTINCT FROM p.memo
    ) OR EXISTS (
        SELECT 1 FROM public.ledger AS l
        JOIN seed_freezes AS f USING (account_id)
        WHERE l.entry_type IN ('이체출금', '출금') AND l.created_at >= f.freeze_at
          AND (f.release_at IS NULL OR l.created_at < f.release_at)
    ) OR EXISTS (
        SELECT 1 FROM public.restriction AS r
        JOIN seed_freezes AS f USING (case_no)
        LEFT JOIN public.restriction AS original ON original.restriction_id = r.releases_id
        WHERE r.account_id <> f.account_id
           OR (r.action = '동결' AND (r.created_at <> f.freeze_at OR r.record_no <> f.record_no))
           OR (r.action = '해제' AND (r.created_at IS DISTINCT FROM f.release_at
               OR original.record_no IS DISTINCT FROM f.record_no
               OR r.record_no <> f.record_no || '-R' OR r.created_at <= original.created_at))
    ) OR EXISTS (
        SELECT 1 FROM seed_freezes AS f
        LEFT JOIN public.restriction AS r ON r.record_no = f.record_no AND r.action = '동결'
        WHERE r.restriction_id IS NULL
           OR (f.release_at IS NOT NULL AND NOT EXISTS (
               SELECT 1 FROM public.restriction AS released
               WHERE released.releases_id = r.restriction_id AND released.action = '해제'
           ))
    ) THEN
        RAISE EXCEPTION 'Original ledger or restriction differs from its FDS scenario';
    END IF;
END;
$$;

SELECT MIN(created_at) AS first_request_at, MAX(created_at) AS last_request_at,
       MAX(processed_at) AS last_processed_at
FROM seed_requests;
SELECT split, status, request_type, COUNT(*) AS requests,
       COUNT(*) FILTER (WHERE anomaly) AS anomalies
FROM seed_requests
GROUP BY split, status, request_type
ORDER BY split, status, request_type;

-- 개발자별 로컬 PostgreSQL에 애플리케이션 역할을 미리 만듭니다.
-- 초기화는 관리자 계정으로 실행할 수 있고, 앱은 별도 역할로 접속합니다.
-- 내부 앱 역할에는 원장 테이블의 조회와 추가 권한을 부여합니다.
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
-- DB 및 스키마 생성 권한은 앱 역할에서 회수합니다.
-- 구조 변경은 DB 소유자 또는 마이그레이션 역할이 수행합니다.
REVOKE CREATE ON DATABASE fink_ledger FROM fink_ledger_app;
REVOKE CREATE ON SCHEMA public FROM fink_ledger_app;

COMMIT;

-- 정상 커밋 후 테이블별 행 수를 조회합니다.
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
