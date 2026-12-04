-- [DB1(외부)]
----------------------------------------------------------
------- !!!!!!!아래 내용을 꼭 확인하고 작업!!!!!!!(외부용)
-- 0. 내부DB 샘플 먼저 재생성후 외부도 내부 생성시와 같이 작업.
-- 1. PostgreSQL에 fink_service DB와 로그인 역할 fink_service_app을 미리 생성합니다(이름 변경가능).
-- 2. application.properties에 아래 설정을 적용합니다.
-- spring.datasource.url=jdbc:postgresql://localhost:5432/fink_service
-- spring.datasource.driver-class-name=org.postgresql.Driver
-- spring.datasource.username=fink_service_app
-- spring.datasource.password=<fink_service_app에 설정한 비밀번호>
-- spring.jpa.hibernate.ddl-auto=none

-- 꼭 init.sql 먼저 복붙해 실행후 아래 코드 복붙 및 실행!! 내부/외부 계정 구분하여 실행 필수!!

-- ** 확정 내용 요약 **
-- 1) account, ledger, restriction, transfer, incident의 데이터 샘플생성 코드입니다.
-- 2) dblink로 원본을 읽고, 외부 원장에는 완료 요청에 연결된 분개만 적재합니다.
-- 3) 임시 테이블에서 파생변수와 FDS 룰 일부를 계산하는 코드가 포함되어 있습니다. 실제로 새 테이블이나 칼럼을 추가하지는 않습니다.
-- 4) 외부 앱에 서비스 테이블의 조회·추가·수정·삭제 권한을 부여하는 코드가 포함되어있습니다(CRUD).
-- 5) tranfer테이블에 요청처리완료시간인 processed_at칼럼을 추가했습니다. FDS모델 탐지 학습시 시점차이로인한 데이터 누수방지를 위함입니다!
-- 6) 구글시트에 init.sql과 init2.sql 실행시 생성되는 테이블,칼럼들과 동일하게 수정해두었습니다.
----------------------------------------------------------
BEGIN;
SET LOCAL TIME ZONE 'Asia/Seoul';
CREATE TABLE public.account (
 account_id bigint PRIMARY KEY, account_no varchar(20) NOT NULL UNIQUE,
 member_id bigint NOT NULL, created_at timestamp NOT NULL
);
CREATE TABLE public.ledger (
 entry_id bigint PRIMARY KEY, tx_no varchar(30) NOT NULL UNIQUE,
 account_id bigint NOT NULL REFERENCES public.account(account_id),
 entry_type varchar(20) NOT NULL CHECK (entry_type IN ('입금','출금','이체입금','이체출금')),
 amount numeric(18,0) NOT NULL CHECK(amount>0), balance_after numeric(18,0) NOT NULL CHECK(balance_after>=0),
 counterparty_account_no varchar(20), memo varchar(50), occurred_at timestamp NOT NULL,
 created_at timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
 CHECK ((entry_type IN ('이체입금','이체출금')) = (counterparty_account_no IS NOT NULL))
);
CREATE TABLE public.restriction (
 restriction_id bigint PRIMARY KEY, record_no varchar(20) NOT NULL UNIQUE,
 account_id bigint NOT NULL REFERENCES public.account(account_id),
 action varchar(10) NOT NULL CHECK(action IN ('동결','해제')), case_no varchar(20),
 registered_at timestamp NOT NULL, created_at timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE TABLE public.transfer (
 request_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
 request_no varchar(30) NOT NULL UNIQUE, account_id bigint NOT NULL REFERENCES public.account(account_id),
 request_type varchar(10) NOT NULL CHECK(request_type IN ('입금','출금','이체')),
 amount numeric(18,0) NOT NULL CHECK(amount>0), to_account_no varchar(30),
 status varchar(10) NOT NULL CHECK(status IN ('완료','거절','처리중')),
 result_tx_no varchar(30) REFERENCES public.ledger(tx_no), created_at timestamp NOT NULL,
 processed_at timestamp,
 CHECK ((status IN ('완료','거절')) = (processed_at IS NOT NULL)),
 CHECK (processed_at IS NULL OR processed_at >= created_at),
 CHECK ((request_type='이체') = (to_account_no IS NOT NULL)),
 CHECK ((status='완료') = (result_tx_no IS NOT NULL))
);
CREATE UNIQUE INDEX uq_transfer_result ON public.transfer(result_tx_no) WHERE result_tx_no IS NOT NULL;
CREATE TABLE public.incident (
 case_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, case_no varchar(20) NOT NULL UNIQUE,
 request_id bigint NOT NULL REFERENCES public.transfer(request_id), detection_rule varchar(100) NOT NULL,
 assignee_id bigint, deadline timestamp, created_at timestamp NOT NULL,
 CHECK(deadline IS NULL OR deadline>=created_at)
);
-- 직원 테이블과 담당자 외래 키는 추후 연결합니다. member_id는 내부 DB의 식별자입니다.
CREATE INDEX ix_account_member ON public.account(member_id);
CREATE INDEX ix_ledger_account_time ON public.ledger(account_id,occurred_at);
CREATE INDEX ix_restriction_account_time ON public.restriction(account_id,registered_at);
CREATE INDEX ix_transfer_account_time ON public.transfer(account_id,created_at);
CREATE INDEX ix_transfer_account_processed ON public.transfer(account_id,processed_at) WHERE processed_at IS NOT NULL;
CREATE INDEX ix_incident_request ON public.incident(request_id);


-- 다른 PostgreSQL DB에서 원본 데이터를 읽는 데 사용하는 확장입니다.
CREATE EXTENSION IF NOT EXISTS dblink;

DO $$ BEGIN
 IF EXISTS(SELECT 1 FROM public.account) OR EXISTS(SELECT 1 FROM public.ledger)
 OR EXISTS(SELECT 1 FROM public.restriction) OR EXISTS(SELECT 1 FROM public.transfer)
 OR EXISTS(SELECT 1 FROM public.incident) THEN RAISE EXCEPTION 'Target must be empty'; END IF;
END $$;
SELECT dblink_connect('fink_source', current_setting('fink.source_conninfo'));
-- 원본 계좌·원장·제한 기록은 같은 읽기 전용 스냅샷에서 조회합니다.
SELECT dblink_exec('fink_source','BEGIN ISOLATION LEVEL REPEATABLE READ READ ONLY');
CREATE TEMP TABLE src_account ON COMMIT DROP AS SELECT * FROM dblink('fink_source',
 'SELECT account_id,account_no,member_id,created_at FROM public.account')
 AS t(account_id bigint,account_no varchar(20),member_id bigint,created_at timestamp);
CREATE TEMP TABLE src_ledger ON COMMIT DROP AS SELECT * FROM dblink('fink_source',
 'SELECT entry_id,tx_no,account_id,entry_type,amount,balance_after,counterparty_account_no,memo,created_at FROM public.ledger')
 AS t(entry_id bigint,tx_no varchar(30),account_id bigint,entry_type varchar(20),amount numeric(18,0),balance_after numeric(18,0),counterparty_account_no varchar(20),memo varchar(50),occurred_at timestamp);
CREATE TEMP TABLE src_restriction ON COMMIT DROP AS SELECT * FROM dblink('fink_source',
 'SELECT restriction_id,record_no,account_id,action,case_no,created_at FROM public.restriction')
 AS t(restriction_id bigint,record_no varchar(20),account_id bigint,action varchar(10),case_no varchar(20),registered_at timestamp);
SELECT dblink_exec('fink_source','COMMIT');
SELECT dblink_disconnect('fink_source');
INSERT INTO public.account SELECT * FROM src_account ORDER BY account_id;
INSERT INTO public.restriction(restriction_id,record_no,account_id,action,case_no,registered_at)
 SELECT * FROM src_restriction ORDER BY restriction_id;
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

-- 완료 요청에는 결과 거래번호가 연결된 주 분개가 있습니다.
-- 이체입금 분개도 같은 이체 요청에 속하므로 이체출금과 함께 복제합니다.
CREATE TEMP TABLE seed_replica_postings ON COMMIT DROP AS
SELECT *
FROM seed_postings
WHERE request_no IS NOT NULL OR entry_type = '????';

-- 원본 분개 ID와 거래 후 잔액을 그대로 보존합니다.
-- 복제에서 제외된 원장 이력이 잔액에 반영되어 있을 수 있습니다.
INSERT INTO public.ledger
    (entry_id, tx_no, account_id, entry_type, amount, balance_after,
     counterparty_account_no, memo, occurred_at)
SELECT l.entry_id, l.tx_no, l.account_id, l.entry_type, l.amount, l.balance_after,
       l.counterparty_account_no, l.memo, l.occurred_at
FROM src_ledger AS l
JOIN seed_replica_postings AS p ON p.tx_no = l.tx_no
ORDER BY l.entry_id;

-- 완료 요청의 결과 거래번호는 공통 시나리오의 요청·분개 연결에서 가져옵니다.
-- 이체는 출금 쪽 번호를 가리키며, 거절 및 처리중 요청에는 분개가 없습니다.
INSERT INTO public.transfer
    (request_no, account_id, request_type, amount, to_account_no, status, result_tx_no, created_at, processed_at)
SELECT r.request_no, r.account_id, r.request_type, r.amount, r.to_account_no, r.status,
       p.tx_no, r.created_at, r.processed_at
FROM seed_requests AS r
LEFT JOIN seed_postings AS p USING (request_no)
ORDER BY r.created_at, r.request_no COLLATE "C";

-- 파생변수의 과거 이력에는 현재 탐지 대상보다 먼저 접수된 요청만 사용합니다.
-- 완료·거절 여부가 필요한 파생변수는 현재 요청 전에 처리 확정된 이력만 사용합니다.
-- 이 데이터셋에서 시간대 없는 시각은 한국 표준시를 의미합니다.
-- 파생변수는 초기화 중 임시 테이블에만 저장하며 커밋하면 임시 테이블이 제거됩니다.
CREATE TEMP TABLE seed_features ON COMMIT DROP AS
SELECT t.request_id, t.request_no, t.created_at, t.request_type, t.amount,
       h.avg_amount_3m, h.count_3m, h.completed_count_3m, h.same_hour_count_3m,
       h.recent_count_1h + 1 AS recent_count_1h,
       h.same_recipient_count_7d + (t.request_type = '이체')::INTEGER AS same_recipient_count_7d,
       h.same_recipient_amount_7d + CASE WHEN t.request_type = '이체' THEN t.amount ELSE 0 END
           AS same_recipient_amount_7d,
       t.request_type = '이체' AND NOT EXISTS (
           SELECT 1 FROM public.transfer AS x
           WHERE x.account_id = t.account_id AND x.to_account_no = t.to_account_no
             AND x.request_type = '이체' AND x.status = '완료'
             AND x.created_at < t.created_at AND x.processed_at < t.created_at
       ) AS is_new_recipient,
       deposit.amount AS last_deposit_amount, deposit.processed_at AS last_deposit_time,
       rejection.rejected_count_1h,
       h.other_recipients_12h + CASE WHEN t.request_type = '이체' AND t.amount >= 1000000
           AND h.current_recipient_count_12h = 0 THEN 1 ELSE 0 END AS unique_recipients_12h,
       h.latest_known_completion, rejection.latest_known_rejection, h.later_completed_requests,
       h.later_rejected_requests
FROM public.transfer AS t
CROSS JOIN LATERAL (
    SELECT AVG(p.amount) FILTER (
               WHERE p.status = '완료' AND p.processed_at >= t.created_at - INTERVAL '3 months'
                 AND p.processed_at < t.created_at AND p.request_type = t.request_type
           ) AS avg_amount_3m,
           COUNT(*) FILTER (
               WHERE p.status = '완료' AND p.processed_at >= t.created_at - INTERVAL '3 months'
                 AND p.processed_at < t.created_at AND p.request_type = t.request_type
           ) AS count_3m,
           COUNT(*) FILTER (
               WHERE p.status = '완료' AND p.created_at >= t.created_at - INTERVAL '3 months' AND p.processed_at < t.created_at
           ) AS completed_count_3m,
           COUNT(*) FILTER (
               WHERE p.status = '완료' AND p.created_at >= t.created_at - INTERVAL '3 months' AND p.processed_at < t.created_at
                 AND EXTRACT(HOUR FROM p.created_at) = EXTRACT(HOUR FROM t.created_at)
           ) AS same_hour_count_3m,
           COUNT(*) FILTER (WHERE p.created_at >= t.created_at - INTERVAL '1 hour') AS recent_count_1h,
           COUNT(*) FILTER (WHERE p.request_type = '이체' AND p.to_account_no = t.to_account_no
               AND p.created_at >= t.created_at - INTERVAL '7 days') AS same_recipient_count_7d,
           COALESCE(SUM(p.amount) FILTER (WHERE p.request_type = '이체'
               AND p.to_account_no = t.to_account_no AND p.created_at >= t.created_at - INTERVAL '7 days'), 0)
               AS same_recipient_amount_7d,
           COUNT(DISTINCT p.to_account_no) FILTER (WHERE p.request_type = '이체'
               AND p.amount >= 1000000 AND p.created_at >= t.created_at - INTERVAL '12 hours')
               AS other_recipients_12h,
           COUNT(*) FILTER (WHERE p.request_type = '이체' AND p.to_account_no = t.to_account_no
               AND p.amount >= 1000000 AND p.created_at >= t.created_at - INTERVAL '12 hours')
               AS current_recipient_count_12h,
           MAX(p.processed_at) FILTER (WHERE p.status = '완료' AND p.created_at >= t.created_at - INTERVAL '3 months' AND p.processed_at < t.created_at)
               AS latest_known_completion,
           COUNT(*) FILTER (WHERE p.status = '완료' AND p.processed_at >= t.created_at)
               AS later_completed_requests,
           COUNT(*) FILTER (WHERE p.status = '거절' AND p.processed_at >= t.created_at)
               AS later_rejected_requests
    FROM public.transfer AS p
    WHERE p.account_id = t.account_id
      AND p.created_at >= t.created_at - INTERVAL '3 months 40 minutes'
      AND p.created_at < t.created_at
) AS h
CROSS JOIN LATERAL (
        SELECT COUNT(*) AS rejected_count_1h, MAX(r.processed_at) AS latest_known_rejection
        FROM public.transfer AS r
        WHERE r.account_id = t.account_id AND r.status = '거절'
          AND r.created_at < t.created_at
          AND r.processed_at >= t.created_at - INTERVAL '1 hour'
          AND r.processed_at < t.created_at
) AS rejection
LEFT JOIN LATERAL (
    SELECT p.amount, p.processed_at
    FROM public.transfer AS p
    WHERE p.account_id = t.account_id AND p.request_type = '입금' AND p.status = '완료'
      AND p.created_at < t.created_at AND p.processed_at < t.created_at
    ORDER BY p.processed_at DESC, p.request_id DESC LIMIT 1
) AS deposit ON TRUE;

CREATE TEMP TABLE seed_rules ON COMMIT DROP AS
SELECT f.*,
       ARRAY_REMOVE(ARRAY[
           CASE WHEN request_type IN ('출금', '이체') AND amount >= 10000000 THEN 'FDS-001' END,
           CASE WHEN count_3m >= 5 AND amount >= 1000000 AND amount >= 5 * avg_amount_3m THEN 'FDS-002' END,
           CASE WHEN created_at::TIME >= TIME '01:00' AND created_at::TIME < TIME '06:00'
                     AND completed_count_3m >= 5 AND same_hour_count_3m = 0 THEN 'FDS-003' END,
           CASE WHEN recent_count_1h >= 5 THEN 'FDS-004' END,
           CASE WHEN request_type = '이체' AND same_recipient_count_7d >= 8
                     AND same_recipient_amount_7d >= 5000000 THEN 'FDS-005' END,
           CASE WHEN request_type = '이체' AND is_new_recipient AND amount >= 3000000 THEN 'FDS-006' END,
           CASE WHEN request_type = '이체' AND last_deposit_time >= created_at - INTERVAL '15 minutes'
                     AND amount >= last_deposit_amount * 0.8 THEN 'FDS-007' END,
           CASE WHEN rejected_count_1h >= 3 THEN 'FDS-008' END,
           CASE WHEN request_type = '이체' AND unique_recipients_12h >= 5 THEN 'FDS-009' END
       ], NULL) AS matched_rules
FROM seed_features AS f;
CREATE UNIQUE INDEX ON seed_rules (request_no);

-- 가상 이상거래 라벨은 시나리오에서 정하고 실제 룰 충족 여부는 별도로 계산합니다.
-- 충족한 룰이 없는 가상 이상거래에는 시나리오 검토 사유를 기록합니다.
INSERT INTO public.incident (case_no, request_id, detection_rule, assignee_id, deadline, created_at)
SELECT c.case_no, t.request_id,
       CASE WHEN CARDINALITY(f.matched_rules) > 0 THEN ARRAY_TO_STRING(f.matched_rules, ',')
            ELSE '가상 이상 시나리오 ' || LPAD(c.scenario::TEXT, 2, '0') || ' 검토' END,
       NULL, c.detected_at + INTERVAL '7 days', c.detected_at
FROM seed_cases AS c
JOIN seed_requests AS r USING (split, block_no, step)
JOIN public.transfer AS t USING (request_no)
JOIN seed_rules AS f USING (request_no)
ORDER BY c.detected_at, c.case_no COLLATE "C";

-- 사건 존재 여부를 학습 라벨로 쓰는 방식은 통제된 샘플 데이터에만 적용합니다.
-- 운영에서는 사건 미등록 요청의 정상 여부가 확정되지 않을 수 있습니다.
CREATE TEMP TABLE seed_summary ON COMMIT DROP AS
SELECT COALESCE(p.split, 'warmup') AS split, COUNT(*) AS requests,
       COUNT(*) FILTER (WHERE i.case_id IS NULL) AS normal_count,
       COUNT(i.case_id) AS anomaly_count
FROM public.transfer AS t
LEFT JOIN seed_period AS p ON t.created_at >= p.starts_at AND t.created_at < p.ends_at
LEFT JOIN public.incident AS i USING (request_id)
GROUP BY COALESCE(p.split, 'warmup');

CREATE TEMP TABLE seed_rule_counts ON COMMIT DROP AS
SELECT p.split, fds.rule_id, COUNT(f.request_id) AS matched,
       COUNT(f.request_id) FILTER (WHERE i.case_id IS NULL) AS matched_normal,
       COUNT(i.case_id) AS matched_anomaly
FROM seed_period AS p
CROSS JOIN LATERAL (
    SELECT 'FDS-' || LPAD(n::TEXT, 3, '0') AS rule_id FROM GENERATE_SERIES(1, 9) AS ids(n)
) AS fds
LEFT JOIN (
    SELECT s.split, f.request_id, m.rule_id
    FROM seed_rules AS f
    JOIN seed_requests AS s USING (request_no)
    CROSS JOIN LATERAL UNNEST(f.matched_rules) AS m(rule_id)
) AS f ON f.split = p.split AND f.rule_id = fds.rule_id
LEFT JOIN public.incident AS i USING (request_id)
GROUP BY p.split, fds.rule_id;

DO $$
BEGIN
    -- 필수 검증에 실패하면 예외를 발생시켜 외부 초기화 트랜잭션을 중단합니다.
    IF (SELECT COUNT(*) FROM public.account) <> 10000
       OR (SELECT COUNT(*) FROM public.ledger) <> (SELECT COUNT(*) FROM seed_replica_postings)
       OR (SELECT COUNT(*) FROM public.restriction) <> 10000
       OR (SELECT COUNT(*) FROM public.transfer) <> (SELECT COUNT(*) FROM seed_requests)
       OR (SELECT COUNT(*) FROM public.incident) <> 21900
       OR (SELECT COUNT(*) FROM seed_rules) <> (SELECT COUNT(*) FROM public.transfer) THEN
        RAISE EXCEPTION 'Unexpected replica fixture counts';
    END IF;
    IF EXISTS (
        SELECT 1 FROM seed_period AS p LEFT JOIN seed_summary AS s USING (split)
        WHERE s.requests IS DISTINCT FROM p.expected_requests::BIGINT
           OR s.anomaly_count IS DISTINCT FROM p.expected_anomalies::BIGINT
    ) OR EXISTS (SELECT 1 FROM seed_rule_counts WHERE matched_normal = 0 OR matched_anomaly = 0) THEN
        RAISE EXCEPTION 'Unexpected fixture split distribution or missing FDS rule coverage';
    END IF;
    IF EXISTS (SELECT * FROM src_account EXCEPT SELECT * FROM public.account)
       OR EXISTS (SELECT * FROM public.account EXCEPT SELECT * FROM src_account)
       OR EXISTS (
           SELECT entry_id, tx_no, account_id, entry_type, amount, balance_after,
                  counterparty_account_no, memo, occurred_at
           FROM public.ledger
           EXCEPT SELECT * FROM src_ledger
       )
       OR EXISTS (SELECT * FROM src_restriction EXCEPT SELECT restriction_id, record_no, account_id,
           action, case_no, registered_at FROM public.restriction)
       OR EXISTS (
           SELECT 1 FROM seed_replica_postings AS p LEFT JOIN public.ledger AS l ON l.entry_id = p.expected_entry_id
           WHERE l.tx_no IS DISTINCT FROM p.tx_no OR l.account_id IS DISTINCT FROM p.account_id
              OR l.entry_type IS DISTINCT FROM p.entry_type OR l.amount IS DISTINCT FROM p.amount
              OR l.balance_after IS DISTINCT FROM p.balance_after OR l.memo IS DISTINCT FROM p.memo
              OR l.occurred_at IS DISTINCT FROM p.occurred_at
              OR l.counterparty_account_no IS DISTINCT FROM p.counterparty
       ) THEN
        RAISE EXCEPTION 'Replica differs from the source snapshot or common scenario';
    END IF;
    IF EXISTS (
        SELECT 1 FROM public.transfer AS t
        LEFT JOIN public.ledger AS l ON l.tx_no = t.result_tx_no
        JOIN seed_requests AS s USING (request_no)
        LEFT JOIN seed_postings AS expected USING (request_no)
        WHERE t.status IS DISTINCT FROM s.status OR t.result_tx_no IS DISTINCT FROM expected.tx_no
          OR t.account_id IS DISTINCT FROM s.account_id OR t.request_type IS DISTINCT FROM s.request_type
          OR t.amount IS DISTINCT FROM s.amount OR t.to_account_no IS DISTINCT FROM s.to_account_no
          OR t.created_at IS DISTINCT FROM s.created_at OR t.processed_at IS DISTINCT FROM s.processed_at
          OR (t.status = '완료' AND (l.entry_id IS NULL OR t.amount <> l.amount OR t.account_id <> l.account_id
              OR t.to_account_no IS DISTINCT FROM l.counterparty_account_no
              OR t.processed_at IS DISTINCT FROM l.occurred_at
              OR l.entry_type <> CASE WHEN t.request_type = '이체' THEN '이체출금' ELSE t.request_type END))
          OR (t.status IN ('거절', '처리중') AND l.entry_id IS NOT NULL)
    ) OR EXISTS (
        SELECT 1 FROM public.incident AS i JOIN public.transfer AS t USING (request_id)
        WHERE i.assignee_id IS NOT NULL OR i.created_at < t.created_at
    ) OR EXISTS (
        SELECT request_id FROM public.incident GROUP BY request_id HAVING COUNT(*) > 1
    ) OR EXISTS (
        SELECT 1 FROM public.restriction AS r
        LEFT JOIN seed_freezes AS f USING (case_no)
        LEFT JOIN public.incident AS i USING (case_no)
        LEFT JOIN public.transfer AS t USING (request_id)
        WHERE f.account_id IS DISTINCT FROM r.account_id OR t.account_id IS DISTINCT FROM r.account_id
           OR f.freeze_at <= i.created_at
           OR r.record_no IS DISTINCT FROM f.record_no || CASE WHEN r.action = '해제' THEN '-R' ELSE '' END
           OR r.registered_at IS DISTINCT FROM CASE WHEN r.action = '해제' THEN f.release_at ELSE f.freeze_at END
    ) OR EXISTS (
        SELECT 1 FROM public.ledger AS l JOIN seed_freezes AS f USING (account_id)
        WHERE l.entry_type IN ('출금', '이체출금') AND l.occurred_at >= f.freeze_at
          AND (f.release_at IS NULL OR l.occurred_at < f.release_at)
    ) THEN
        RAISE EXCEPTION 'Invalid transfer, incident, or restriction mapping';
    END IF;
    IF EXISTS (
        SELECT 1 FROM seed_features
        WHERE latest_known_completion >= created_at OR latest_known_rejection >= created_at
           OR last_deposit_time >= created_at
    ) THEN
        RAISE EXCEPTION 'Future outcome leaked into an as-of feature';
    END IF;
END;
$$;

SELECT split, requests, normal_count, anomaly_count,
       ROUND(100.0 * anomaly_count / requests, 2) AS anomaly_percent
FROM seed_summary
ORDER BY CASE split WHEN 'warmup' THEN 0 WHEN 'train' THEN 1 WHEN 'validation' THEN 2 ELSE 3 END;
SELECT split, rule_id, matched, matched_normal, matched_anomaly
FROM seed_rule_counts ORDER BY split, rule_id;
SELECT s.split, t.status, t.request_type, COUNT(*) AS requests,
       COUNT(i.case_id) AS anomalies
FROM public.transfer AS t JOIN seed_requests AS s USING (request_no)
LEFT JOIN public.incident AS i USING (request_id)
GROUP BY s.split, t.status, t.request_type ORDER BY s.split, t.status, t.request_type;
SELECT s.split,
       COUNT(*) FILTER (WHERE CARDINALITY(f.matched_rules) = 1) AS single_rule,
       COUNT(*) FILTER (WHERE CARDINALITY(f.matched_rules) > 1) AS multiple_rules,
       COUNT(*) FILTER (WHERE CARDINALITY(f.matched_rules) = 0 AND i.case_id IS NOT NULL) AS anomalies_without_rule,
       COUNT(*) FILTER (WHERE f.completed_count_3m < 5 AND f.created_at::TIME >= TIME '01:00'
                        AND f.created_at::TIME < TIME '06:00') AS night_insufficient_history
FROM seed_rules AS f JOIN seed_requests AS s USING (request_no)
LEFT JOIN public.incident AS i USING (request_id)
GROUP BY s.split ORDER BY s.split;

-- 개별 조건별로 임계값 미만·동일·초과 건수를 집계합니다.
-- 위의 룰 충족 건수는 각 룰의 모든 조건을 함께 적용한 결과입니다.
SELECT s.split, bounds.predicate,
       COUNT(*) FILTER (WHERE bounds.actual < bounds.threshold) AS below,
       COUNT(*) FILTER (WHERE bounds.actual = bounds.threshold) AS equal,
       COUNT(*) FILTER (WHERE bounds.actual > bounds.threshold) AS above
FROM seed_rules AS f
JOIN seed_requests AS s USING (request_no)
CROSS JOIN LATERAL (VALUES
    ('001_amount', CASE WHEN f.request_type IN ('출금', '이체') THEN f.amount END, 10000000),
    ('002_prior_count', f.count_3m, 5),
    ('002_amount', f.amount, 1000000),
    ('002_amount_multiple', f.amount, 5 * f.avg_amount_3m),
    ('003_completed_history', f.completed_count_3m, 5),
    ('003_matching_hour', f.same_hour_count_3m, 0),
    ('004_recent_count', f.recent_count_1h, 5),
    ('005_recipient_count', CASE WHEN f.request_type = '이체' THEN f.same_recipient_count_7d END, 8),
    ('005_recipient_amount', CASE WHEN f.request_type = '이체' THEN f.same_recipient_amount_7d END, 5000000),
    ('006_new_recipient_amount', CASE WHEN f.is_new_recipient THEN f.amount END, 3000000),
    ('007_seconds_since_deposit', CASE WHEN f.request_type = '이체'
        THEN EXTRACT(EPOCH FROM f.created_at - f.last_deposit_time) END, 900),
    ('007_deposit_amount_ratio', CASE WHEN f.request_type = '이체' THEN f.amount END, f.last_deposit_amount * 0.8),
    ('008_rejected_count', f.rejected_count_1h, 3),
    ('009_recipient_count', CASE WHEN f.request_type = '이체' THEN f.unique_recipients_12h END, 5),
    ('009_amount', CASE WHEN f.request_type = '이체' THEN f.amount END, 1000000)
) AS bounds(predicate, actual, threshold)
GROUP BY s.split, bounds.predicate
ORDER BY s.split, bounds.predicate;
SELECT MIN(created_at) AS first_request_at, MAX(created_at) AS last_request_at,
       COUNT(*) FILTER (WHERE later_completed_requests > 0) AS requests_with_later_completion_excluded,
       COUNT(*) FILTER (WHERE later_rejected_requests > 0) AS requests_with_later_rejection_excluded
FROM seed_features;
SELECT (SELECT COUNT(*) FROM src_ledger) AS original_ledger_rows,
       (SELECT COUNT(*) FROM public.ledger) AS replica_ledger_rows,
       (SELECT COUNT(*) FROM src_ledger) - (SELECT COUNT(*) FROM public.ledger) AS omitted_ledger_rows;

DO $$ BEGIN
IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'fink_service_app') THEN
-- 비소유자·비슈퍼유저인 fink_service_app이 있을 때 소유자 역할로 권한을 설정합니다.
-- 서비스 테이블 5개에 조회·추가·수정·삭제 권한을 부여합니다. 외래 키 제약은 적용되며 TRUNCATE 권한은 부여하지 않습니다.

GRANT USAGE ON SCHEMA public TO fink_service_app;
REVOKE ALL ON public.account,public.ledger,public.restriction,public.transfer,public.incident FROM fink_service_app;
GRANT SELECT,INSERT,UPDATE,DELETE ON public.account,public.ledger,public.restriction,public.transfer,public.incident TO fink_service_app;
GRANT USAGE,SELECT ON SEQUENCE public.transfer_request_id_seq,public.incident_case_id_seq TO fink_service_app;


ELSE RAISE NOTICE 'fink_service_app does not exist; permissions skipped'; END IF;
END $$;
COMMIT;

-- 정상 커밋 후 외부 테이블별 행 수를 조회합니다.
SELECT 'account' AS table_name, COUNT(*) FROM public.account
UNION ALL SELECT 'ledger', COUNT(*) FROM public.ledger
UNION ALL SELECT 'restriction', COUNT(*) FROM public.restriction
UNION ALL SELECT 'transfer', COUNT(*) FROM public.transfer
UNION ALL SELECT 'incident', COUNT(*) FROM public.incident;
