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
-- 외부 DB(fink_service)의 같은 쿼리 세션에서 실행 전에 아래 SET의 접속 정보를 채워 실행합니다.
-- SET fink.source_conninfo = 'host=127.0.0.1 port=5432 dbname=fink_ledger user=fink_ledger_app password=<내부 DB 접속 비밀번호>';
-- 이전 실행이 오류로 중단됐다면 ROLLBACK;을 먼저 실행한 후 SET을 실행합니다.

-- ** 확정 내용 요약 **
-- 1) account, ledger, restriction, transfer, incident의 데이터 샘플생성 코드입니다.
-- 2) dblink로 원본을 읽고, 외부 원장에는 완료 요청에 연결된 분개만 적재합니다.
-- 3) 임시 테이블에서 파생변수와 FDS 규칙을 계산합니다. 최신 테이블 및 컬럼 변경은 아래 변경 내용을 참고합니다.
-- 4) 외부 앱에 서비스 테이블의 조회·추가·수정·삭제 권한을 부여하는 코드가 포함되어있습니다(CRUD).
-- 5) tranfer테이블에 요청처리완료시간인 processed_at칼럼을 추가했습니다. FDS모델 탐지 학습시 시점차이로인한 데이터 누수방지를 위함입니다!
-- 6) 구글시트에 init.sql과 init2.sql 실행시 생성되는 테이블,칼럼들과 동일하게 수정해두었습니다.
--
-- ** 2026.12.06 변경 내용 **
-- 1) incident에 risk_level(저위험/고위험)을 추가하고 progress에 확정된 13개 상태와 처리자 제약을 적용했습니다.
-- 2) 알림, 진행 이력, 관련 원장, 소명·증빙·대조, 보고서·결재선·최종 결재, 직원·직급 샘플을 추가했습니다.
-- 3) 단순 오탐, 수동·자동 소명, 재소명, 기한 초과, 홀딩 해제, 최초 동결·유지·해제, 반려 후 재상신 및 대기를 구성합니다.
-- 4) transfer 359,600행, incident 21,900행, restriction 10,000행을 유지합니다.
--    사본 원장은 초기 예치금 10,000행을 계속 제외하며 예상 437,668 → 428,971행입니다.
-- 5) FDS-001~009의 조건을 유지하고 변경 전후 이력에 재적용합니다. 예상 709건의 충족 여부가 바뀝니다.
-- 6) 변경 요청·원장 ID, 잔액, 후속 거래 및 FDS 영향 집계와 원본·사본 무결성 검증을 추가했습니다.
--    위 건수는 생성식 재현 결과입니다. 변경 SQL을 PostgreSQL에서 실행하지 않았습니다.
--
-- ** 2026.12.09 변경 내용 (서버1 엔티티 반영) **
-- 1) credential, device, audit, request_log, identity 테이블을 추가했습니다. 시드 데이터는 없습니다.
-- 2) audit에 request_id, source_ip, method_name 칸을, request_log에 created_at 칸을 시트 칸에 더했습니다.
-- 3) 새 테이블 5개와 시퀀스 4개를 fink_service_app 권한에 추가했습니다.
--
-- ** 2026.12.11 변경 내용 (시황 터미널) **
-- 1) fink_service_app에 employee 조회 권한을 추가했습니다. 로그인한 직원 번호를 사번으로 바꿔 시황 초대 직원(market.analyst)인지 확인합니다.
--    추가·수정·삭제 권한은 부여하지 않습니다.
--
-- ** 2026.12.16 변경 내용 (직원 PC 등록) **
-- 1) workstation(등록된 회사 PC, 시트 21번)과 audit에 로컬 테스트 데이터를 적재합니다.
-- 2) fink_service_app에 workstation 조회·추가·수정 권한과 role 조회 권한을 추가했습니다.
--
-- ** 2026.12.17 변경 내용 (요청 로그) **
-- 1) request_log 테이블과 권한을 뺐습니다. 요청 로그는 로그 파일로 남기고 Loki에 1년 보관합니다.
----------------------------------------------------------
BEGIN;
SET LOCAL TIME ZONE 'Asia/Seoul';
DO $$
BEGIN
    IF NULLIF(BTRIM(current_setting('fink.source_conninfo', true)), '') IS NULL THEN
        RAISE EXCEPTION 'fink.source_conninfo 설정이 필요합니다.'
            USING HINT = '이 스크립트 상단의 SET 예시를 현재 외부 DB 쿼리 세션에서 먼저 실행하세요.';
    END IF;
END $$;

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
 risk_level varchar(10) NOT NULL CHECK (risk_level IN ('저위험', '고위험')),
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

CREATE TEMP TABLE seed_original_requests ON COMMIT DROP AS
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
CREATE UNIQUE INDEX ON seed_original_requests (request_no);

-- 원본과 사본에서 같은 업무 시간표를 생성합니다. 위험군은 더미 시나리오 입력입니다.
CREATE TEMP TABLE seed_case_plan ON COMMIT DROP AS
WITH candidates AS (
    SELECT c.*, r.request_no, r.status AS original_status,
           f.freeze_at, f.release_at, f.seq AS freeze_sequence,
           1 + (c.account_id - 1) % 10 AS staff_number,
           11 + (c.account_id - 1) % 2 AS lead_number,
           (SELECT MAX(ends_at) FROM seed_period) AS snapshot_at,
           af.freeze_at AS account_freeze_at, af.release_at AS account_release_at
    FROM seed_cases AS c
    JOIN seed_original_requests AS r USING (split, block_no, step, account_id)
    LEFT JOIN seed_freezes AS f USING (case_no)
    LEFT JOIN seed_freezes AS af ON af.account_id = c.account_id
), waiting AS (
    SELECT case_no FROM candidates
    WHERE freeze_at IS NULL AND original_status <> '처리중'
      AND detected_at > snapshot_at - INTERVAL '72 hours'
      AND detected_at <= snapshot_at - INTERVAL '5 minutes'
      AND (account_freeze_at IS NULL OR account_freeze_at > snapshot_at OR account_release_at <= detected_at)
    ORDER BY (original_status = '거절') DESC, detected_at DESC, case_no LIMIT 1
), expired AS (
    SELECT case_no FROM candidates
    WHERE freeze_at IS NULL AND original_status = '거절'
      AND detected_at BETWEEN snapshot_at - INTERVAL '7 days' AND snapshot_at - INTERVAL '72 hours'
      AND (account_freeze_at IS NULL OR account_freeze_at > snapshot_at OR account_release_at <= detected_at)
    ORDER BY detected_at DESC, case_no LIMIT 1
), scenarios AS (
    SELECT c.*, CASE
        WHEN release_at IS NOT NULL AND freeze_sequence % 10 = 0 THEN '반려재상신'
        WHEN release_at IS NOT NULL THEN '동결해제'
        WHEN freeze_at IS NOT NULL AND freeze_sequence % 10 = 0 THEN '결재대기'
        WHEN freeze_at IS NOT NULL THEN '동결유지'
        WHEN original_status = '처리중' THEN '검토대기'
        WHEN c.case_no = (SELECT case_no FROM waiting) THEN '소명대기'
        WHEN c.case_no = (SELECT case_no FROM expired) THEN '기한초과'
        WHEN scenario = 4 AND detected_at < snapshot_at - INTERVAL '13 hours' THEN '12시간자동'
        WHEN scenario = 5 THEN '재소명'
        WHEN scenario IN (1, 6, 7, 9) THEN '고위험자동'
        WHEN scenario IN (2, 8) THEN '직원소명'
        ELSE '단순오탐'
    END AS workflow
    FROM candidates AS c
), requests AS (
    SELECT s.*, CASE
        WHEN freeze_at IS NOT NULL OR workflow IN ('소명대기', '기한초과', '고위험자동', '재소명')
            THEN detected_at
        WHEN workflow = '12시간자동' THEN detected_at + INTERVAL '12 hours'
        WHEN workflow = '직원소명' THEN detected_at + INTERVAL '2 minutes'
    END AS requested_at,
    CASE WHEN freeze_at IS NOT NULL OR workflow IN ('소명대기', '기한초과', '고위험자동', '재소명')
         THEN '고위험' ELSE '저위험' END AS risk_level
    FROM scenarios AS s
), submissions AS (
    SELECT q.*,
        CASE WHEN workflow NOT IN ('소명대기', '기한초과')
             THEN requested_at + INTERVAL '2 minutes' END AS submitted_at,
        CASE WHEN freeze_at IS NOT NULL THEN freeze_at + INTERVAL '5 minutes'
             WHEN workflow = '재소명' THEN requested_at + INTERVAL '6 minutes' END AS requested_again_at
    FROM requests AS q
)
SELECT s.*, requested_again_at + INTERVAL '5 minutes' AS submitted_again_at,
       CASE WHEN requested_again_at IS NOT NULL THEN requested_again_at + INTERVAL '72 hours'
            WHEN requested_at IS NOT NULL THEN detected_at + INTERVAL '72 hours' END AS deadline,
       CASE WHEN workflow = '단순오탐' THEN detected_at + INTERVAL '10 seconds'
            WHEN freeze_at IS NULL AND submitted_at IS NOT NULL
                THEN COALESCE(requested_again_at + INTERVAL '5 minutes', submitted_at) + INTERVAL '2 minutes'
       END AS cleared_at
FROM submissions AS s;
CREATE UNIQUE INDEX ON seed_case_plan (request_no);
CREATE UNIQUE INDEX ON seed_case_plan (case_no);

CREATE TEMP TABLE seed_requests ON COMMIT DROP AS
WITH timing AS (
    SELECT r.*, p.freeze_at AS case_freeze_at,
           CASE
               WHEN p.workflow IN ('검토대기', '소명대기', '기한초과') THEN NULL
               WHEN p.freeze_at IS NOT NULL THEN p.freeze_at
               WHEN p.cleared_at IS NOT NULL THEN GREATEST(r.processed_at, p.cleared_at + INTERVAL '1 second')
               ELSE r.processed_at
           END AS effective_at
    FROM seed_original_requests AS r LEFT JOIN seed_case_plan AS p USING (request_no)
)
SELECT t.split, t.block_no, t.step, t.account_id, t.request_type, t.amount,
       t.recipient_id, t.to_account_no, t.created_at, t.effective_at AS processed_at,
       t.anomaly, t.scenario, t.reject, t.effective_at IS NULL AS pending, t.memo,
       CASE WHEN t.effective_at IS NULL THEN '처리중'
            WHEN t.case_freeze_at IS NOT NULL OR t.status = '거절'
                 OR (t.request_type <> '입금' AND f.account_id IS NOT NULL) THEN '거절'
            ELSE '완료' END AS status, t.request_no
FROM timing AS t
LEFT JOIN seed_freezes AS f ON f.account_id = t.account_id
    AND t.effective_at >= f.freeze_at AND (t.effective_at < f.release_at OR f.release_at IS NULL);
CREATE UNIQUE INDEX ON seed_requests (split, block_no, step);
CREATE UNIQUE INDEX ON seed_requests (request_no);

-- 초기 예치금은 계좌 정보로 결정하며 이후 거래 결과를 참조하지 않습니다.
-- 샘플 원장은 processed_at을 분개 시각으로 사용합니다. 운영에서는 응답 수신 시각이 다를 수 있습니다.
CREATE TEMP TABLE seed_original_postings ON COMMIT DROP AS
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
    FROM seed_original_requests AS r WHERE r.status = '완료'
    UNION ALL
    SELECT r.recipient_id, '이체입금', r.amount, a.account_no, r.memo, r.processed_at,
           r.request_no || ':I', NULL
    FROM seed_original_requests AS r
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
SELECT expected_entry_id, account_id, entry_type, amount, counterparty, memo, occurred_at, request_no, stable_key,
       'TX-' || TO_CHAR(occurred_at, 'YYYYMMDD') || '-' || LPAD(UPPER(TO_HEX(daily_no)), 6, '0') AS tx_no,
       SUM(CASE WHEN entry_type IN ('입금', '이체입금') THEN amount ELSE -amount END) OVER (
           PARTITION BY account_id ORDER BY expected_entry_id ROWS UNBOUNDED PRECEDING
       ) AS balance_after
FROM numbered;
CREATE UNIQUE INDEX ON seed_original_postings (stable_key);

-- 이체의 양쪽 분개에 동일한 처리 시각을 적용하고 기존 ID와 번호를 보존합니다.
CREATE TEMP TABLE seed_postings ON COMMIT DROP AS
WITH moved AS (
    SELECT original.expected_entry_id, original.account_id, original.entry_type, original.amount,
           original.counterparty, original.memo, original.stable_key, original.request_no, original.tx_no,
           CASE WHEN r.request_no IS NULL THEN original.occurred_at ELSE r.processed_at END AS occurred_at
    FROM seed_original_postings AS original
    LEFT JOIN seed_requests AS r ON r.request_no = LEFT(original.stable_key, LENGTH(original.stable_key) - 2)
    WHERE r.request_no IS NULL OR r.status = '완료'
)
SELECT moved.*,
       SUM(CASE WHEN entry_type IN ('입금', '이체입금') THEN amount ELSE -amount END) OVER (
           PARTITION BY account_id ORDER BY occurred_at, stable_key COLLATE "C" ROWS UNBOUNDED PRECEDING
       ) AS balance_after
FROM moved;
CREATE UNIQUE INDEX ON seed_postings (expected_entry_id);

CREATE TEMP TABLE seed_request_changes ON COMMIT DROP AS
SELECT old.request_no, old.account_id, old.recipient_id, old.status AS old_status,
       new.status AS new_status, old.processed_at AS old_processed_at, new.processed_at AS new_processed_at
FROM seed_original_requests AS old JOIN seed_requests AS new USING (request_no)
WHERE (old.status, old.processed_at) IS DISTINCT FROM (new.status, new.processed_at);

CREATE TEMP TABLE seed_posting_changes ON COMMIT DROP AS
SELECT old.expected_entry_id AS entry_id, old.tx_no, old.account_id,
       old.occurred_at AS old_occurred_at, new.occurred_at AS new_occurred_at,
       old.balance_after AS old_balance, new.balance_after AS new_balance
FROM seed_original_postings AS old LEFT JOIN seed_postings AS new USING (expected_entry_id)
WHERE (old.occurred_at, old.balance_after) IS DISTINCT FROM (new.occurred_at, new.balance_after);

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
           OR r.processed_at < r.created_at
           OR (r.split = 'warmup' AND (r.created_at < TIMESTAMP '2026-03-01' OR r.created_at >= TIMESTAMP '2026-06-01'))
           OR (r.split <> 'warmup' AND (r.created_at < p.starts_at OR r.created_at >= p.ends_at))
    ) OR EXISTS (SELECT 1 FROM seed_postings WHERE amount <= 0 OR balance_after < 0)
      OR EXISTS (
          SELECT 1 FROM seed_case_plan AS c JOIN seed_requests AS r USING (request_no)
          WHERE (r.processed_at IS NOT NULL AND r.processed_at <= c.detected_at)
             OR (c.freeze_at IS NOT NULL AND
                 (r.status <> '거절' OR r.processed_at IS DISTINCT FROM c.freeze_at))
      ) THEN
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
WHERE request_no IS NOT NULL OR entry_type = '이체입금';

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
-- 변경 전후 이력에 같은 FDS 조건을 적용합니다. 기준 시각은 기존 거래 요청 시각을 유지합니다.
CREATE TEMP TABLE seed_fds_requests ON COMMIT DROP AS
SELECT false AS baseline, request_id, request_no, account_id, request_type, amount,
       to_account_no, status, created_at, processed_at
FROM public.transfer
UNION ALL
SELECT true, t.request_id, r.request_no, r.account_id, r.request_type, r.amount,
       r.to_account_no, r.status, r.created_at, r.processed_at
FROM seed_original_requests AS r JOIN public.transfer AS t USING (request_no);
CREATE INDEX ON seed_fds_requests (baseline, account_id, created_at);
CREATE INDEX ON seed_fds_requests (baseline, account_id, processed_at);
ANALYZE seed_fds_requests;

CREATE TEMP TABLE seed_all_features ON COMMIT DROP AS
SELECT t.baseline, t.request_id, t.request_no, t.created_at, t.request_type, t.amount,
       h.avg_amount_3m, h.count_3m, h.completed_count_3m, h.same_hour_count_3m,
       h.recent_count_1h + 1 AS recent_count_1h,
       h.same_recipient_count_7d + (t.request_type = '이체')::INTEGER AS same_recipient_count_7d,
       h.same_recipient_amount_7d + CASE WHEN t.request_type = '이체' THEN t.amount ELSE 0 END
           AS same_recipient_amount_7d,
       t.request_type = '이체' AND NOT EXISTS (
           SELECT 1 FROM seed_fds_requests AS x
           WHERE x.baseline = t.baseline AND x.account_id = t.account_id AND x.to_account_no = t.to_account_no
             AND x.request_type = '이체' AND x.status = '완료'
             AND x.created_at < t.created_at AND x.processed_at < t.created_at
       ) AS is_new_recipient,
       deposit.amount AS last_deposit_amount, deposit.processed_at AS last_deposit_time,
       rejection.rejected_count_1h,
       h.other_recipients_12h + CASE WHEN t.request_type = '이체' AND t.amount >= 1000000
           AND h.current_recipient_count_12h = 0 THEN 1 ELSE 0 END AS unique_recipients_12h,
       h.latest_known_completion, rejection.latest_known_rejection, h.later_completed_requests,
       h.later_rejected_requests
FROM seed_fds_requests AS t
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
    FROM seed_fds_requests AS p
    WHERE p.baseline = t.baseline AND p.account_id = t.account_id
      AND p.created_at >= t.created_at - INTERVAL '3 months 40 minutes'
      AND p.created_at < t.created_at
) AS h
CROSS JOIN LATERAL (
        SELECT COUNT(*) AS rejected_count_1h, MAX(r.processed_at) AS latest_known_rejection
        FROM seed_fds_requests AS r
        WHERE r.baseline = t.baseline AND r.account_id = t.account_id AND r.status = '거절'
          AND r.created_at < t.created_at
          AND r.processed_at >= t.created_at - INTERVAL '1 hour'
          AND r.processed_at < t.created_at
) AS rejection
LEFT JOIN LATERAL (
    SELECT p.amount, p.processed_at
    FROM seed_fds_requests AS p
    WHERE p.baseline = t.baseline AND p.account_id = t.account_id AND p.request_type = '입금' AND p.status = '완료'
      AND p.created_at < t.created_at AND p.processed_at < t.created_at
    ORDER BY p.processed_at DESC, p.request_id DESC LIMIT 1
) AS deposit ON TRUE;

CREATE TEMP TABLE seed_all_rules ON COMMIT DROP AS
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
FROM seed_all_features AS f;
CREATE UNIQUE INDEX ON seed_all_rules (baseline, request_no);

CREATE TEMP TABLE seed_rules ON COMMIT DROP AS
SELECT * FROM seed_all_rules WHERE NOT baseline;
CREATE UNIQUE INDEX ON seed_rules (request_no);

CREATE TEMP TABLE seed_fds_changes ON COMMIT DROP AS
SELECT after.request_id, after.request_no, changed.rule_id, changed.old_match, changed.new_match
FROM seed_rules AS after
JOIN seed_all_rules AS before ON before.baseline AND before.request_no = after.request_no
CROSS JOIN LATERAL (
    SELECT rules.rule_id, rules.rule_id = ANY (before.matched_rules) AS old_match,
           rules.rule_id = ANY (after.matched_rules) AS new_match
    FROM (SELECT DISTINCT rule_id
          FROM UNNEST(before.matched_rules || after.matched_rules) AS matched(rule_id)) AS rules
) AS changed
WHERE changed.old_match <> changed.new_match;

-- 가상 이상거래 라벨은 시나리오에서 정하고 실제 룰 충족 여부는 별도로 계산합니다.
-- 충족한 룰이 없는 가상 이상거래에는 시나리오 검토 사유를 기록합니다.
INSERT INTO public.incident (case_no, request_id, detection_rule, risk_level, assignee_id, deadline, created_at)
SELECT c.case_no, t.request_id,
       CASE WHEN CARDINALITY(f.matched_rules) > 0 THEN ARRAY_TO_STRING(f.matched_rules, ',')
            ELSE '가상 이상 시나리오 ' || LPAD(c.scenario::TEXT, 2, '0') || ' 검토' END,
       c.risk_level, NULL, c.deadline, c.detected_at
FROM seed_case_plan AS c
JOIN public.transfer AS t ON t.request_no = c.request_no
JOIN seed_rules AS f ON f.request_no = c.request_no
ORDER BY c.detected_at, c.case_no COLLATE "C";

-- 분포 검증은 생성기에 저장된 샘플 플래그만 사용합니다. 사건 기록으로 학습 라벨을 추론하지 않습니다.
CREATE TEMP TABLE seed_summary ON COMMIT DROP AS
SELECT split, COUNT(*) AS requests,
       COUNT(*) FILTER (WHERE NOT anomaly) AS normal_count,
       COUNT(*) FILTER (WHERE anomaly) AS anomaly_count
FROM seed_requests GROUP BY split;

CREATE TEMP TABLE seed_rule_counts ON COMMIT DROP AS
SELECT p.split, fds.rule_id, COUNT(f.request_id) AS matched,
       COUNT(*) FILTER (WHERE NOT f.anomaly) AS matched_normal,
       COUNT(*) FILTER (WHERE f.anomaly) AS matched_anomaly
FROM seed_period AS p
CROSS JOIN LATERAL (
    SELECT 'FDS-' || LPAD(n::text, 3, '0') AS rule_id FROM GENERATE_SERIES(1, 9) AS ids(n)
) AS fds
LEFT JOIN (
    SELECT s.split, s.anomaly, f.request_id, m.rule_id
    FROM seed_rules AS f JOIN seed_requests AS s USING (request_no)
    CROSS JOIN LATERAL UNNEST(f.matched_rules) AS m(rule_id)
) AS f ON f.split = p.split AND f.rule_id = fds.rule_id
GROUP BY p.split, fds.rule_id;

DO $$
BEGIN
    -- 필수 검증에 실패하면 예외를 발생시켜 외부 초기화 트랜잭션을 중단합니다.
    IF (SELECT COUNT(*) FROM public.account) <> 10000
       OR (SELECT COUNT(*) FROM public.ledger) <> (SELECT COUNT(*) FROM seed_replica_postings)
       OR (SELECT COUNT(*) FROM public.restriction) <> 10000
       OR (SELECT COUNT(*) FROM public.transfer) <> (SELECT COUNT(*) FROM seed_requests)
       OR (SELECT COUNT(*) FROM public.incident) <> 21900
       OR (SELECT COUNT(*) FROM src_ledger) - (SELECT COUNT(*) FROM public.ledger) <> 10000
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
        WHERE i.created_at < t.created_at OR t.processed_at <= i.created_at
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
        SELECT 1 FROM seed_rules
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
       COUNT(*) FILTER (WHERE s.anomaly) AS synthetic_scenarios
FROM public.transfer AS t JOIN seed_requests AS s USING (request_no)
GROUP BY s.split, t.status, t.request_type ORDER BY s.split, t.status, t.request_type;
SELECT s.split,
       COUNT(*) FILTER (WHERE CARDINALITY(f.matched_rules) = 1) AS single_rule,
       COUNT(*) FILTER (WHERE CARDINALITY(f.matched_rules) > 1) AS multiple_rules,
       COUNT(*) FILTER (WHERE CARDINALITY(f.matched_rules) = 0 AND s.anomaly) AS scenarios_without_rule,
       COUNT(*) FILTER (WHERE f.completed_count_3m < 5 AND f.created_at::TIME >= TIME '01:00'
                        AND f.created_at::TIME < TIME '06:00') AS night_insufficient_history
FROM seed_rules AS f JOIN seed_requests AS s USING (request_no)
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
FROM seed_rules;
SELECT (SELECT COUNT(*) FROM src_ledger) AS original_ledger_rows,
       (SELECT COUNT(*) FROM public.ledger) AS replica_ledger_rows,
       (SELECT COUNT(*) FROM src_ledger) - (SELECT COUNT(*) FROM public.ledger) AS omitted_ledger_rows;

-- 서비스 DB 9, 11~20번 테이블. 기존 8번 transfer와 10번 incident의 행은 보존합니다.
CREATE TABLE public.employee (
    employee_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    employee_no varchar(20) NOT NULL UNIQUE,
    name varchar(50) NOT NULL,
    phone varchar(20) NOT NULL,
    pw_hash varchar(255) NOT NULL
);

CREATE TABLE public.role (
    role_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    employee_id bigint NOT NULL REFERENCES public.employee(employee_id),
    version integer NOT NULL CHECK (version > 0),
    role varchar(50) NOT NULL CHECK (role IN ('사원', '팀장')),
    valid_from timestamp NOT NULL,
    UNIQUE (employee_id, version)
);
CREATE INDEX ix_role_employee_valid_from ON public.role (employee_id, valid_from DESC, version DESC);

ALTER TABLE public.incident
    ADD CONSTRAINT uq_incident_request UNIQUE (request_id),
    ADD CONSTRAINT fk_incident_assignee FOREIGN KEY (assignee_id)
        REFERENCES public.employee(employee_id);

CREATE TABLE public.notification (
    notification_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    member_id bigint NOT NULL,
    type varchar(20) NOT NULL CHECK (type IN ('탐지', '소명요청', '결과')),
    title varchar(100) NOT NULL,
    read_at timestamp
);
CREATE INDEX ix_notification_member ON public.notification (member_id);

CREATE TABLE public.progress (
    event_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    case_id bigint NOT NULL REFERENCES public.incident(case_id),
    stage varchar(20) NOT NULL CHECK (stage IN (
        '탐지', '검토중', '소명요청', '소명도착', '재소명요청', '기한초과', '상신',
        '반려', '오탐종결', '홀딩해제', '동결', '동결유지', '동결해제'
    )),
    actor_id bigint REFERENCES public.employee(employee_id),
    created_at timestamp NOT NULL,
    CHECK (
        (stage IN ('탐지', '소명도착', '기한초과') AND actor_id IS NULL)
        OR stage = '소명요청'
        OR (stage IN ('검토중', '재소명요청', '상신', '반려', '오탐종결', '홀딩해제',
                      '동결', '동결유지', '동결해제') AND actor_id IS NOT NULL)
    )
);
CREATE INDEX ix_progress_case_time ON public.progress (case_id, created_at, event_id);

CREATE TABLE public.involvement (
    case_id bigint NOT NULL REFERENCES public.incident(case_id),
    entry_id bigint NOT NULL REFERENCES public.ledger(entry_id),
    PRIMARY KEY (case_id, entry_id)
);
CREATE INDEX ix_involvement_entry ON public.involvement (entry_id);

CREATE TABLE public.explanation (
    explanation_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    explanation_no varchar(20) NOT NULL UNIQUE
        CHECK (explanation_no ~ '^EX-[0-9]{8}-[0-9]{1,8}$'),
    case_id bigint NOT NULL REFERENCES public.incident(case_id),
    member_id bigint NOT NULL,
    relationship varchar(30) NOT NULL,
    narrative text NOT NULL,
    created_at timestamp NOT NULL
);
CREATE INDEX ix_explanation_case_time ON public.explanation (case_id, created_at);

CREATE TABLE public.evidence (
    file_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    explanation_id bigint NOT NULL REFERENCES public.explanation(explanation_id),
    file_name varchar(200) NOT NULL,
    storage_key varchar(300) NOT NULL UNIQUE
);
CREATE INDEX ix_evidence_explanation ON public.evidence (explanation_id);

CREATE TABLE public.verification (
    check_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    explanation_id bigint NOT NULL REFERENCES public.explanation(explanation_id),
    entry_id bigint REFERENCES public.ledger(entry_id),
    item varchar(50) NOT NULL,
    verdict varchar(10) NOT NULL CHECK (verdict IN ('일치', '불일치', '확인불가')),
    checked_by bigint NOT NULL REFERENCES public.employee(employee_id)
);
CREATE INDEX ix_verification_explanation ON public.verification (explanation_id);

CREATE TABLE public.report (
    report_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    report_no varchar(20) NOT NULL,
    case_id bigint NOT NULL REFERENCES public.incident(case_id),
    version integer NOT NULL CHECK (version > 0),
    supersedes_id bigint REFERENCES public.report(report_id),
    status varchar(10) NOT NULL CHECK (status IN ('대기', '승인', '반려')),
    action varchar(20) NOT NULL CHECK (action IN ('해제', '동결유지')),
    opinion text,
    drafted_by bigint NOT NULL REFERENCES public.employee(employee_id),
    signature_key varchar(300),
    created_at timestamp NOT NULL,
    UNIQUE (report_no, version),
    CHECK ((version = 1) = (supersedes_id IS NULL)),
    CHECK (supersedes_id <> report_id)
);
CREATE INDEX ix_report_case_time ON public.report (case_id, created_at);

CREATE TABLE public.approver (
    line_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    report_id bigint NOT NULL REFERENCES public.report(report_id),
    step integer NOT NULL CHECK (step IN (1, 2)),
    employee_id bigint NOT NULL REFERENCES public.employee(employee_id),
    UNIQUE (report_id, step)
);

CREATE TABLE public.approval (
    decision_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    line_id bigint NOT NULL UNIQUE REFERENCES public.approver(line_id),
    decision boolean NOT NULL,
    comment text,
    signature_key varchar(300),
    created_at timestamp NOT NULL,
    CHECK (decision OR (comment IS NOT NULL AND comment ~ '[^[:space:]]'))
);

-- 가상 직원의 공통 로컬 테스트 비밀번호는 FinkSeedOnly!2026입니다.
INSERT INTO public.employee (employee_no, name, phone, pw_hash)
SELECT 'TEST-' || LPAD(n::text, 3, '0'), '테스트 직원 ' || n,
       '000-0000-' || LPAD(n::text, 4, '0'),
       '$2a$10$.kCwQLqxSzWBgpBsTW68r.R8XoE92QUa0OSV5/bk.M5cdWu6hX47O'
FROM GENERATE_SERIES(1, 12) AS g(n)
ORDER BY n;

-- 소명 기한초과 자동 동결의 감사 식별자. 로그인용 비밀번호나 직급을 부여하지 않는다.
-- 00000001: 원장 등록자 및 progress의 '동결' 처리자(이 행의 employee_id).
-- 00000002: 원장 승인자 필드에 기록하는 기한 정책 실행 식별자.
INSERT INTO public.employee (employee_no, name, phone, pw_hash)
VALUES ('00000001', '자동 동결 시스템 등록', '', '!SYSTEM_NO_LOGIN'),
       ('00000002', '자동 동결 시스템 정책 실행', '', '!SYSTEM_NO_LOGIN');

INSERT INTO public.role (employee_id, version, role, valid_from)
SELECT employee_id, 1,
       CASE WHEN employee_no >= 'TEST-011' THEN '팀장' ELSE '사원' END,
       (SELECT MIN(starts_at) FROM seed_period)
FROM public.employee
WHERE employee_no NOT IN ('00000001', '00000002')
ORDER BY employee_id;

CREATE TEMP TABLE seed_case_workflow ON COMMIT DROP AS
SELECT c.*, i.case_id, i.request_id, a.member_id, t.request_type, t.amount, t.to_account_no,
       t.status, t.processed_at, staff.employee_id AS assignee_id, lead.employee_id AS lead_id
FROM seed_case_plan AS c
JOIN public.incident AS i USING (case_no)
JOIN public.transfer AS t USING (request_id)
JOIN public.account AS a ON a.account_id = c.account_id
-- 이체 테스트 회원의 소명 사건은 같은 테스트 사원과 팀장이 이어서 처리한다.
JOIN public.employee AS staff ON staff.employee_no =
    CASE WHEN a.member_id IN (3009, 3508) THEN 'TEST-001'
         ELSE 'TEST-' || LPAD(c.staff_number::text, 3, '0') END
JOIN public.employee AS lead ON lead.employee_no =
    CASE WHEN a.member_id IN (3009, 3508) THEN 'TEST-011'
         ELSE 'TEST-' || LPAD(c.lead_number::text, 3, '0') END;
CREATE UNIQUE INDEX ON seed_case_workflow (case_id);

UPDATE public.incident AS i
SET assignee_id = w.assignee_id
FROM seed_case_workflow AS w
WHERE i.case_id = w.case_id AND w.workflow <> '검토대기';

CREATE TEMP TABLE seed_workflow_submissions ON COMMIT DROP AS
SELECT w.case_id, w.member_id, w.assignee_id, w.request_type, w.amount, w.to_account_no,
       w.workflow, w.freeze_at, s.round, s.submitted_at, s.submitted_at + INTERVAL '1 minute' AS checked_at,
       'EX-' || TO_CHAR(s.submitted_at, 'YYYYMMDD') || '-' ||
           LPAD((w.case_id * 2 + s.round - 1)::text, 8, '0') AS explanation_no
FROM seed_case_workflow AS w
CROSS JOIN LATERAL (VALUES (1, w.submitted_at), (2, w.submitted_again_at)) AS s(round, submitted_at)
WHERE s.submitted_at IS NOT NULL;
CREATE UNIQUE INDEX ON seed_workflow_submissions (explanation_no);

INSERT INTO public.explanation (explanation_no, case_id, member_id, relationship, narrative, created_at)
SELECT explanation_no, case_id, member_id,
       CASE WHEN request_type = '이체' THEN '거래처' ELSE '본인' END,
       CASE WHEN round = 2 THEN '추가 증빙 제출. ' ELSE '' END ||
           CASE WHEN request_type = '이체'
                THEN '물품대금 이체 요청. 수취 계좌 ' || to_account_no || ', 금액 ' || amount || '원.'
                ELSE '본인 계좌 ' || request_type || ' 요청. 금액 ' || amount || '원.' END,
       submitted_at
FROM seed_workflow_submissions
ORDER BY submitted_at, case_id, round;

INSERT INTO public.evidence (explanation_id, file_name, storage_key)
SELECT e.explanation_id, files.file_name, 'fixtures/fds/' || e.explanation_no || '/' || files.file_key
FROM public.explanation AS e JOIN seed_workflow_submissions AS s USING (explanation_no)
CROSS JOIN LATERAL (VALUES
    ('거래요청확인서.pdf', 'request.pdf', true),
    (CASE WHEN s.request_type = '이체' THEN '거래계약서.pdf' ELSE '자금출처확인서.pdf' END,
     'support.pdf', s.round = 2 OR (s.freeze_at IS NULL AND s.workflow <> '재소명'))
) AS files(file_name, file_key, include_file)
WHERE files.include_file
ORDER BY e.explanation_id, files.file_key;

CREATE TEMP TABLE seed_workflow_reports ON COMMIT DROP AS
SELECT w.case_id, w.assignee_id, w.lead_id, v.version,
       'RP-' || TO_CHAR(w.detected_at, 'YYYYMMDD') || '-' || LPAD(w.case_id::text, 8, '0') AS report_no,
       CASE WHEN w.release_at IS NULL THEN '동결유지' ELSE '해제' END AS action,
       CASE WHEN w.workflow = '결재대기' THEN '대기'
            WHEN w.workflow = '반려재상신' AND v.version = 1 THEN '반려' ELSE '승인' END AS status,
       w.freeze_at + CASE WHEN v.version = 1 THEN INTERVAL '20 minutes' ELSE INTERVAL '35 minutes' END AS drafted_at,
       CASE WHEN w.workflow <> '결재대기' THEN
            w.freeze_at + CASE WHEN v.version = 1 THEN INTERVAL '25 minutes' ELSE INTERVAL '40 minutes' END
       END AS decided_at
FROM seed_case_workflow AS w
CROSS JOIN GENERATE_SERIES(1, CASE WHEN w.workflow = '반려재상신' THEN 2 ELSE 1 END) AS v(version)
WHERE w.freeze_at IS NOT NULL;

INSERT INTO public.report (report_no, case_id, version, status, action, opinion, drafted_by, signature_key, created_at)
SELECT report_no, case_id, version, status, action,
       CASE WHEN action = '동결유지' THEN '추가 자료로 거래 목적을 확인할 수 없어 동결유지를 제안함.'
            WHEN status = '반려' THEN '추가 자료의 거래 목적을 확인하여 해제를 제안함.'
            ELSE '거래 요청과 추가 자료를 다시 대조한 결과를 근거로 해제를 제안함.' END,
       assignee_id, 'fixtures/fds/signatures/' || report_no || '/' || version || '-draft.png', drafted_at
FROM seed_workflow_reports WHERE version = 1
ORDER BY drafted_at, case_id;

INSERT INTO public.report (report_no, case_id, version, supersedes_id, status, action, opinion,
                           drafted_by, signature_key, created_at)
SELECT w.report_no, w.case_id, w.version, prior.report_id, w.status, w.action,
       '반려 의견을 반영해 추가 증빙의 요청 금액과 거래 목적을 재확인함.',
       w.assignee_id, 'fixtures/fds/signatures/' || w.report_no || '/' || w.version || '-draft.png', w.drafted_at
FROM seed_workflow_reports AS w
JOIN public.report AS prior ON prior.report_no = w.report_no AND prior.version = w.version - 1
WHERE w.version = 2
ORDER BY w.drafted_at, w.case_id;

INSERT INTO public.approver (report_id, step, employee_id)
SELECT r.report_id, line.step, line.employee_id
FROM public.report AS r
JOIN seed_workflow_reports AS w USING (report_no, version)
CROSS JOIN LATERAL (VALUES (1, w.assignee_id), (2, w.lead_id)) AS line(step, employee_id)
ORDER BY r.report_id, line.step;

INSERT INTO public.approval (line_id, decision, comment, signature_key, created_at)
SELECT l.line_id, w.status = '승인',
       CASE WHEN w.status = '반려' THEN '제출된 계약 증빙과 요청 목적의 일치 여부를 다시 확인해 주세요.' END,
       'fixtures/fds/signatures/' || w.report_no || '/' || w.version || '-decision.png', w.decided_at
FROM seed_workflow_reports AS w JOIN public.report AS r USING (report_no, version)
JOIN public.approver AS l ON l.report_id = r.report_id AND l.step = 2
WHERE w.decided_at IS NOT NULL
ORDER BY w.decided_at, l.line_id;

CREATE TEMP TABLE seed_workflow_events ON COMMIT DROP AS
SELECT w.case_id, events.stage, events.actor_id, events.event_time AS event_at
FROM seed_case_workflow AS w
CROSS JOIN LATERAL (VALUES
    ('탐지', NULL::bigint, w.detected_at),
    ('검토중', w.assignee_id, CASE WHEN w.workflow = '단순오탐' THEN w.detected_at + INTERVAL '5 seconds'
                                WHEN w.workflow = '직원소명' THEN w.detected_at + INTERVAL '1 minute' END),
    ('소명요청', CASE WHEN w.workflow = '직원소명' THEN w.assignee_id END, w.requested_at),
    ('소명도착', NULL, w.submitted_at),
    ('검토중', w.assignee_id, w.submitted_at + INTERVAL '1 minute'),
    ('재소명요청', w.assignee_id, w.requested_again_at),
    ('소명도착', NULL, w.submitted_again_at),
    ('검토중', w.assignee_id, w.submitted_again_at + INTERVAL '1 minute'),
    ('기한초과', NULL, CASE WHEN w.workflow = '기한초과' THEN w.deadline END),
    ('오탐종결', w.assignee_id, CASE WHEN w.workflow = '단순오탐' THEN w.cleared_at END),
    ('홀딩해제', w.assignee_id, w.cleared_at),
    ('동결', w.assignee_id, w.freeze_at),
    ('검토중', w.assignee_id, CASE WHEN w.workflow = '반려재상신'
                                 THEN w.freeze_at + INTERVAL '30 minutes' END),
    ('동결해제', w.assignee_id, w.release_at)
) AS events(stage, actor_id, event_time)
WHERE events.event_time IS NOT NULL
UNION ALL
SELECT case_id, '상신', assignee_id, drafted_at FROM seed_workflow_reports
UNION ALL
SELECT case_id, '반려', lead_id, decided_at FROM seed_workflow_reports WHERE status = '반려'
UNION ALL
SELECT case_id, '동결유지', lead_id, decided_at FROM seed_workflow_reports WHERE status = '승인' AND action = '동결유지';

INSERT INTO public.progress (case_id, stage, actor_id, created_at)
SELECT case_id, stage, actor_id, event_at FROM seed_workflow_events
ORDER BY case_id, event_at, stage;

CREATE TEMP TABLE seed_workflow_notifications ON COMMIT DROP AS
SELECT w.case_id, w.member_id, events.type, events.title, events.sent_at, NULL::timestamp AS read_at
FROM seed_case_workflow AS w
CROSS JOIN LATERAL (VALUES
    ('탐지', '출금거래 일시제한', CASE WHEN w.risk_level = '저위험' THEN w.detected_at END),
    ('소명요청', '소명서류 요청', w.requested_at),
    ('소명요청', '추가 소명서류 요청', w.requested_again_at),
    ('결과', CASE WHEN w.workflow = '단순오탐' THEN '단순 오탐 처리' ELSE '일시제한 해제' END, w.cleared_at),
    ('결과', '계좌동결', w.freeze_at),
    ('결과', '계좌동결 해제', w.release_at)
) AS events(type, title, sent_at)
WHERE events.sent_at IS NOT NULL;

INSERT INTO public.notification (member_id, type, title, read_at)
SELECT member_id, type, title, read_at
FROM seed_workflow_notifications ORDER BY sent_at, case_id, title;

-- 실제 룰에 기여했고 요청 시점까지 완료되어 결과 원장 번호를 알 수 있던 과거 거래만 연결합니다.
CREATE TEMP TABLE seed_workflow_entries ON COMMIT DROP AS
SELECT w.case_id, l.entry_id
FROM seed_case_workflow AS w
JOIN public.transfer AS t USING (request_id)
JOIN seed_rules AS f ON f.request_no = w.request_no
JOIN public.transfer AS p ON p.account_id = t.account_id AND p.created_at < t.created_at
    AND p.created_at >= t.created_at - INTERVAL '3 months 40 minutes'
    AND p.status = '완료' AND p.processed_at < t.created_at
JOIN public.ledger AS l ON l.tx_no = p.result_tx_no
WHERE ('FDS-002' = ANY (f.matched_rules)
       AND p.request_type = t.request_type AND p.processed_at >= t.created_at - INTERVAL '3 months')
   OR ('FDS-004' = ANY (f.matched_rules) AND p.created_at >= t.created_at - INTERVAL '1 hour')
   OR ('FDS-005' = ANY (f.matched_rules) AND p.request_type = '이체'
       AND p.to_account_no = t.to_account_no AND p.created_at >= t.created_at - INTERVAL '7 days')
   OR ('FDS-007' = ANY (f.matched_rules) AND p.request_type = '입금'
       AND p.request_id = (
           SELECT latest.request_id FROM public.transfer AS latest
           WHERE latest.account_id = t.account_id AND latest.request_type = '입금'
             AND latest.status = '완료' AND latest.created_at < t.created_at
             AND latest.processed_at = f.last_deposit_time
           ORDER BY latest.request_id DESC LIMIT 1
       ))
   OR ('FDS-009' = ANY (f.matched_rules) AND p.request_type = '이체' AND p.amount >= 1000000
       AND p.created_at >= t.created_at - INTERVAL '12 hours');

INSERT INTO public.involvement (case_id, entry_id)
SELECT case_id, entry_id FROM seed_workflow_entries
ORDER BY case_id, entry_id;

INSERT INTO public.verification (explanation_id, entry_id, item, verdict, checked_by)
SELECT e.explanation_id, checks.entry_id, checks.item, checks.verdict, s.assignee_id
FROM public.explanation AS e JOIN seed_workflow_submissions AS s USING (explanation_no)
LEFT JOIN LATERAL (
    SELECT x.entry_id FROM public.involvement AS x JOIN public.ledger AS l USING (entry_id)
    WHERE x.case_id = s.case_id ORDER BY l.occurred_at DESC, x.entry_id LIMIT 1
) AS prior ON true
CROSS JOIN LATERAL (VALUES
    (NULL::bigint, '거래 요청 금액', '일치', true),
    (NULL::bigint, '거래 목적 증빙', CASE
        WHEN s.round = 1 AND (s.freeze_at IS NOT NULL OR s.workflow = '재소명') THEN '확인불가'
        WHEN s.workflow IN ('동결유지', '결재대기') THEN '확인불가' ELSE '일치' END, true),
    (prior.entry_id, '관련 원장 거래 시각', '일치', prior.entry_id IS NOT NULL)
) AS checks(entry_id, item, verdict, include_check)
WHERE checks.include_check
ORDER BY e.explanation_id, checks.item;

DO $$
BEGIN
    IF (SELECT COUNT(*) FROM public.employee WHERE employee_no NOT IN ('00000001', '00000002')) <> 12
       OR (SELECT COUNT(*) FROM public.employee
           WHERE employee_no IN ('00000001', '00000002') AND phone = '' AND pw_hash = '!SYSTEM_NO_LOGIN') <> 2
       OR EXISTS (
           SELECT 1 FROM public.role AS r JOIN public.employee AS e USING (employee_id)
           WHERE e.employee_no IN ('00000001', '00000002')
       )
       OR (SELECT COUNT(*) FROM public.role WHERE role = '사원') <> 10
       OR (SELECT COUNT(*) FROM public.role WHERE role = '팀장') <> 2
       OR (SELECT COUNT(*) FROM public.progress WHERE stage = '탐지')
           <> (SELECT COUNT(*) FROM public.incident)
       OR EXISTS (
           SELECT 1 FROM seed_case_workflow AS w
           LEFT JOIN public.progress AS p ON p.case_id = w.case_id AND p.stage = '탐지'
           WHERE p.stage IS DISTINCT FROM '탐지' OR p.actor_id IS NOT NULL
              OR p.created_at IS DISTINCT FROM w.detected_at
       ) THEN
        RAISE EXCEPTION 'Invalid staff or detection history fixture';
    END IF;

    IF (SELECT COUNT(DISTINCT workflow) FROM seed_case_workflow) <> 12
       OR EXISTS (
           SELECT 1 FROM seed_case_workflow AS w JOIN public.incident AS i USING (case_id)
           WHERE i.risk_level <> w.risk_level OR i.deadline IS DISTINCT FROM w.deadline
              OR i.assignee_id IS DISTINCT FROM CASE WHEN w.workflow <> '검토대기' THEN w.assignee_id END
              OR (w.risk_level = '고위험' AND w.requested_at IS DISTINCT FROM w.detected_at)
              OR (w.workflow = '12시간자동' AND
                  w.requested_at IS DISTINCT FROM w.detected_at + INTERVAL '12 hours')
              OR (w.workflow = '직원소명' AND w.requested_at >= w.detected_at + INTERVAL '12 hours')
              OR (w.workflow IN ('검토대기', '소명대기', '기한초과') AND w.status <> '처리중')
              OR (w.cleared_at IS NOT NULL AND (w.status = '처리중' OR w.processed_at <= w.cleared_at))
              OR (w.freeze_at IS NOT NULL AND
                  (w.status <> '거절' OR w.processed_at IS DISTINCT FROM w.freeze_at))
       ) OR EXISTS (
           SELECT case_id, stage, actor_id, created_at FROM public.progress
           EXCEPT ALL SELECT case_id, stage, actor_id, event_at FROM seed_workflow_events
       ) OR EXISTS (
           SELECT case_id, stage, actor_id, event_at FROM seed_workflow_events
           EXCEPT ALL SELECT case_id, stage, actor_id, created_at FROM public.progress
       ) OR EXISTS (
           SELECT 1 FROM public.progress AS p
           WHERE p.actor_id IS NOT NULL AND (
               SELECT role FROM public.role
               WHERE employee_id = p.actor_id AND valid_from <= p.created_at
               ORDER BY valid_from DESC, version DESC LIMIT 1
           ) IS DISTINCT FROM CASE WHEN p.stage IN ('반려', '동결유지') THEN '팀장' ELSE '사원' END
       ) THEN
        RAISE EXCEPTION 'Invalid hold, risk level or case event timeline';
    END IF;

    IF EXISTS (
        SELECT 1 FROM seed_workflow_notifications AS n JOIN seed_case_workflow AS w USING (case_id)
        WHERE n.member_id <> w.member_id OR n.sent_at < w.detected_at OR n.read_at < n.sent_at
           OR NOT EXISTS (
               SELECT 1 FROM seed_workflow_events AS event
               WHERE event.case_id = n.case_id AND event.event_at = n.sent_at
                 AND (n.type, n.title, event.stage) IN (
                     ('탐지', '출금거래 일시제한', '탐지'), ('소명요청', '소명서류 요청', '소명요청'),
                     ('소명요청', '추가 소명서류 요청', '재소명요청'), ('결과', '단순 오탐 처리', '오탐종결'),
                     ('결과', '일시제한 해제', '홀딩해제'), ('결과', '계좌동결', '동결'),
                     ('결과', '계좌동결 해제', '동결해제')
                 )
           )
    ) OR EXISTS (
        SELECT member_id, type, title, read_at FROM public.notification
        EXCEPT ALL SELECT member_id, type, title, read_at FROM seed_workflow_notifications
    ) OR EXISTS (
        SELECT member_id, type, title, read_at FROM seed_workflow_notifications
        EXCEPT ALL SELECT member_id, type, title, read_at FROM public.notification
    ) THEN
        RAISE EXCEPTION 'Invalid notification fixture';
    END IF;

    IF (SELECT COUNT(*) FROM public.involvement) <> (SELECT COUNT(*) FROM seed_workflow_entries)
       OR EXISTS (
           SELECT 1 FROM public.involvement AS x
           JOIN seed_case_workflow AS w USING (case_id)
           JOIN public.transfer AS t ON t.request_id = w.request_id
           JOIN public.ledger AS l USING (entry_id)
           WHERE l.account_id <> w.account_id OR l.occurred_at >= t.created_at
              OR NOT EXISTS (SELECT 1 FROM seed_workflow_entries AS e
                             WHERE e.case_id = x.case_id AND e.entry_id = x.entry_id)
       ) OR EXISTS (
           SELECT 1 FROM seed_case_workflow AS w
           JOIN seed_rules AS f ON f.request_no = w.request_no
           JOIN public.incident AS i USING (case_id)
           WHERE i.detection_rule IS DISTINCT FROM
               COALESCE(NULLIF(ARRAY_TO_STRING(f.matched_rules, ','), ''),
                        '가상 이상 시나리오 ' || LPAD(w.scenario::text, 2, '0') || ' 검토')
       ) THEN
        RAISE EXCEPTION 'Invalid FDS rule or past ledger reference';
    END IF;

    IF EXISTS (
        SELECT 1 FROM public.explanation AS e
        JOIN seed_case_workflow AS w USING (case_id)
        JOIN seed_workflow_submissions AS s USING (explanation_no)
        WHERE e.member_id <> w.member_id OR e.created_at IS DISTINCT FROM s.submitted_at
           OR CASE WHEN s.round = 1
                   THEN e.created_at <= w.requested_at OR e.created_at > w.detected_at + INTERVAL '72 hours'
                   ELSE e.created_at <= w.requested_again_at OR e.created_at > w.deadline END
           OR (s.round = 2 AND w.requested_again_at <= w.submitted_at)
           OR NOT EXISTS (SELECT 1 FROM public.evidence AS material
                          WHERE material.explanation_id = e.explanation_id)
    ) OR EXISTS (
        SELECT 1 FROM public.explanation GROUP BY case_id HAVING COUNT(*) > 2
    ) OR EXISTS (
        SELECT 1 FROM public.verification AS v
        JOIN public.explanation AS e USING (explanation_id)
        JOIN seed_workflow_submissions AS s USING (explanation_no)
        WHERE (v.entry_id IS NOT NULL AND NOT EXISTS (
            SELECT 1 FROM public.involvement AS x
            WHERE x.case_id = e.case_id AND x.entry_id = v.entry_id
        )) OR (
            SELECT role FROM public.role
            WHERE employee_id = v.checked_by AND valid_from <= s.checked_at
            ORDER BY valid_from DESC, version DESC LIMIT 1
        ) IS DISTINCT FROM '사원'
    ) OR EXISTS (
        SELECT 1 FROM seed_case_workflow AS w
        WHERE w.freeze_at IS NOT NULL AND NOT EXISTS (
            SELECT 1 FROM seed_workflow_submissions AS s
            JOIN public.explanation AS e USING (explanation_no)
            JOIN public.verification AS v USING (explanation_id)
            WHERE s.case_id = w.case_id AND s.round = 1 AND s.checked_at < w.freeze_at
              AND v.checked_by = w.assignee_id AND v.item = '거래 목적 증빙' AND v.verdict = '확인불가'
        )
    ) OR EXISTS (
        SELECT 1 FROM public.progress AS p JOIN public.explanation AS e USING (case_id)
        WHERE p.stage = '오탐종결'
    ) OR EXISTS (
        SELECT 1 FROM public.progress AS p JOIN public.report AS r USING (case_id)
        WHERE p.stage = '오탐종결'
    ) THEN
        RAISE EXCEPTION 'Invalid explanation or verification fixture';
    END IF;

    IF EXISTS (
        SELECT 1
        FROM public.report AS r
        LEFT JOIN public.report AS previous ON previous.report_id = r.supersedes_id
        LEFT JOIN public.approver AS draft ON draft.report_id = r.report_id AND draft.step = 1
        LEFT JOIN public.approver AS lead ON lead.report_id = r.report_id AND lead.step = 2
        LEFT JOIN public.approval AS decision ON decision.line_id = lead.line_id
        WHERE (r.version > 1 AND (
                  previous.report_no IS DISTINCT FROM r.report_no
                  OR previous.case_id IS DISTINCT FROM r.case_id
                  OR previous.version IS DISTINCT FROM r.version - 1
                  OR previous.status IS DISTINCT FROM '반려'
                  OR NOT EXISTS (
                      SELECT 1 FROM public.approver AS prior_line
                      JOIN public.approval AS prior_decision USING (line_id)
                      WHERE prior_line.report_id = previous.report_id AND prior_line.step = 2
                        AND NOT prior_decision.decision AND prior_decision.created_at < r.created_at
                        AND EXISTS (
                            SELECT 1 FROM public.progress AS p
                            WHERE p.case_id = r.case_id AND p.stage = '검토중' AND p.actor_id = r.drafted_by
                              AND p.created_at > prior_decision.created_at AND p.created_at < r.created_at
                        )
                  )
              ))
           OR draft.employee_id IS DISTINCT FROM r.drafted_by
           OR lead.employee_id IS NULL OR lead.employee_id = r.drafted_by
           OR r.status IS DISTINCT FROM CASE
                  WHEN decision.decision THEN '승인'
                  WHEN NOT decision.decision THEN '반려'
                  ELSE '대기' END
           OR decision.created_at <= r.created_at
           OR NOT EXISTS (
                SELECT 1 FROM public.explanation AS e JOIN public.verification AS v USING (explanation_id)
                JOIN seed_workflow_submissions AS s USING (explanation_no)
                WHERE e.case_id = r.case_id AND s.round = 2 AND s.checked_at < r.created_at
           )
           OR (
                SELECT role FROM public.role
                WHERE employee_id = r.drafted_by AND valid_from <= r.created_at
                ORDER BY valid_from DESC, version DESC LIMIT 1
           ) IS DISTINCT FROM '사원'
           OR (
                SELECT role FROM public.role
                WHERE employee_id = lead.employee_id
                  AND valid_from <= COALESCE(decision.created_at, r.created_at)
                ORDER BY valid_from DESC, version DESC LIMIT 1
           ) IS DISTINCT FROM '팀장'
    ) OR EXISTS (
        SELECT 1 FROM public.approval AS a JOIN public.approver AS l USING (line_id)
        WHERE l.step <> 2
    ) THEN
        RAISE EXCEPTION 'Invalid report revision, approval line or staff role';
    END IF;

    IF EXISTS (
        SELECT 1 FROM public.report AS r
        JOIN seed_case_workflow AS w USING (case_id)
        JOIN public.approver AS l ON l.report_id = r.report_id AND l.step = 2
        JOIN public.approval AS a ON a.line_id = l.line_id
        WHERE a.decision AND (
            w.freeze_at IS NULL OR w.freeze_at >= a.created_at
            OR (r.action = '해제' AND (w.release_at IS NULL OR w.release_at <= a.created_at))
            OR (r.action = '동결유지' AND w.release_at <= a.created_at)
        )
    ) OR EXISTS (
        SELECT 1 FROM seed_case_workflow AS w
        WHERE w.release_at IS NOT NULL AND NOT EXISTS (
            SELECT 1 FROM public.report AS r
            JOIN public.approver AS l ON l.report_id = r.report_id AND l.step = 2
            JOIN public.approval AS a ON a.line_id = l.line_id
            WHERE r.case_id = w.case_id AND r.action = '해제'
              AND a.decision AND a.created_at < w.release_at
        )
    ) THEN
        RAISE EXCEPTION 'Approved action does not match the existing freeze timeline';
    END IF;
END $$;

-- 초기 예치금을 제외한 원장 및 공통 restriction 열을 양방향으로 비교합니다.
CREATE TEMP TABLE seed_replica_differences ON COMMIT DROP AS
WITH expected_ledger AS (
    SELECT s.* FROM src_ledger AS s JOIN seed_replica_postings AS p ON p.expected_entry_id = s.entry_id
), actual_ledger AS (
    SELECT entry_id, tx_no, account_id, entry_type, amount, balance_after,
           counterparty_account_no, memo, occurred_at FROM public.ledger
), actual_restriction AS (
    SELECT restriction_id, record_no, account_id, action, case_no, registered_at FROM public.restriction
)
SELECT 'ledger' AS table_name, 'missing' AS difference, entry_id AS row_id
FROM (SELECT * FROM expected_ledger EXCEPT SELECT * FROM actual_ledger) AS missing
UNION ALL
SELECT 'ledger', 'unexpected', entry_id
FROM (SELECT * FROM actual_ledger EXCEPT SELECT * FROM expected_ledger) AS unexpected
UNION ALL
SELECT 'restriction', 'missing', restriction_id
FROM (SELECT * FROM src_restriction EXCEPT SELECT * FROM actual_restriction) AS missing
UNION ALL
SELECT 'restriction', 'unexpected', restriction_id
FROM (SELECT * FROM actual_restriction EXCEPT SELECT * FROM src_restriction) AS unexpected;

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM seed_replica_differences) THEN
        RAISE EXCEPTION 'Source and replica ledger or restriction differ';
    END IF;
END $$;

-- 앱 샘플 변경 내역. PostgreSQL에서 실행하면 임시 테이블을 삭제하기 전에 집계합니다.
SELECT (SELECT COUNT(*) FROM seed_original_postings) AS source_ledger_before,
       (SELECT COUNT(*) FROM seed_postings) AS source_ledger_after,
       (SELECT COUNT(*) FROM seed_original_postings) - 10000 AS replica_ledger_before,
       (SELECT COUNT(*) FROM public.ledger) AS replica_ledger_after,
       (SELECT COUNT(*) FROM seed_request_changes) AS directly_changed_requests,
       COUNT(*) FILTER (WHERE new_occurred_at IS NULL) AS removed_postings,
       COUNT(*) FILTER (WHERE new_occurred_at <> old_occurred_at) AS moved_postings,
       COUNT(*) FILTER (WHERE new_balance <> old_balance) AS changed_balances,
       COUNT(*) FILTER (WHERE new_occurred_at::date <> old_occurred_at::date) AS retained_tx_no_date_mismatches
FROM seed_posting_changes;

WITH affected_accounts AS (
    SELECT account_id, MIN(LEAST(old_occurred_at, new_occurred_at)) AS changed_at
    FROM seed_posting_changes GROUP BY account_id
)
SELECT COUNT(*) AS affected_later_requests
FROM seed_requests AS r
LEFT JOIN affected_accounts AS sender ON sender.account_id = r.account_id
LEFT JOIN affected_accounts AS recipient ON recipient.account_id = r.recipient_id
WHERE r.created_at > LEAST(sender.changed_at, recipient.changed_at)
  AND NOT EXISTS (SELECT 1 FROM seed_request_changes AS c WHERE c.request_no = r.request_no);

SELECT workflow, risk_level, COUNT(*) AS cases FROM seed_case_workflow
GROUP BY workflow, risk_level ORDER BY workflow, risk_level;
SELECT COUNT(DISTINCT request_id) AS fds_changed_requests FROM seed_fds_changes;
SELECT rule_id, COUNT(*) FILTER (WHERE old_match) AS lost_matches,
       COUNT(*) FILTER (WHERE new_match) AS gained_matches
FROM seed_fds_changes GROUP BY rule_id ORDER BY rule_id;
SELECT COUNT(*) FILTER (WHERE table_name = 'ledger') AS ledger_differences,
       COUNT(*) FILTER (WHERE table_name = 'restriction') AS restriction_differences
FROM seed_replica_differences;
SELECT change.*, t.request_id, i.case_id
FROM seed_request_changes AS change JOIN public.transfer AS t USING (request_no)
LEFT JOIN public.incident AS i USING (request_id)
ORDER BY t.request_id;
SELECT * FROM seed_posting_changes ORDER BY entry_id;
SELECT * FROM seed_fds_changes ORDER BY request_id, rule_id;

-- 서버1 엔티티가 쓰는 테이블 5개 (member_id는 서버2 값이라 FK 없이 숫자만 가짐)
-- credential 간편비밀번호
CREATE TABLE public.credential (
    member_id    BIGINT       PRIMARY KEY,
    pin_hash     VARCHAR(255) NOT NULL,
    failed_count INT          NOT NULL,
    locked       TIMESTAMP
);

-- device 등록 기기
CREATE TABLE public.device (
    device_id   BIGINT       GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    member_id   BIGINT       NOT NULL UNIQUE,
    device_uuid VARCHAR(100) NOT NULL UNIQUE,
    created_at  TIMESTAMP    NOT NULL
);

-- audit 감사 로그 (request_id, source_ip, method_name은 시트에 없는 추가 칸)
CREATE TABLE public.audit (
    log_id      BIGINT       GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    employee_id BIGINT       REFERENCES public.employee(employee_id),
    member_id   BIGINT,
    action      VARCHAR(30)  NOT NULL,
    target_type VARCHAR(20),
    target_key  VARCHAR(30),
    success     BOOLEAN      NOT NULL,
    error_code  VARCHAR(50),
    request_id  VARCHAR(36),
    source_ip   VARCHAR(45),
    method_name VARCHAR(100),
    created_at  TIMESTAMP    NOT NULL
);

-- identity 본인 확인 결과 (주민번호와 셀카는 저장하지 않음, 시트에 없는 새 테이블)
CREATE TABLE public.identity (
    identity_id BIGINT       GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    member_id   BIGINT       NOT NULL,
    card_id     VARCHAR(36)  NOT NULL UNIQUE,
    id_type     VARCHAR(10)  NOT NULL CHECK (id_type IN ('RESIDENT', 'DRIVER')),
    face_score  REAL         NOT NULL,
    account_id  BIGINT,
    photo_key   VARCHAR(300),
    created_at  TIMESTAMP    NOT NULL
);

-- workstation 등록된 회사 PC (시트 21번)
CREATE TABLE public.workstation (
    workstation_id  BIGINT      GENERATED ALWAYS AS IDENTITY PRIMARY KEY,       -- PC 번호 (DB가 1씩 늘려 줌)
    device_name     VARCHAR(30) NOT NULL UNIQUE,                                -- PC 이름 (BANK-PC-001)
    device_key_hash VARCHAR(64) NOT NULL UNIQUE,                                -- 인증서의 SHA-256 해시 64자리
    status          VARCHAR(10) NOT NULL CHECK (status IN ('등록', '해지')),     -- 두 값만 들어가게 막기
    created_at      TIMESTAMP   NOT NULL                                        -- 상태가 마지막으로 바뀐 시각
);

-- 사원 TEST-001, 팀장 TEST-011은 기존 직원 시드를 사용한다.
-- 실제 mTLS 테스트 전 같은 세션에서 fink.seed_pc_001_sha256에 BANK-PC-001 클라이언트 인증서
-- DER의 SHA-256 지문(소문자 64자리)을 설정할 수 있다. 기본 해시는 DB 전용 가상 지문이다.
INSERT INTO public.workstation (device_name, device_key_hash, status, created_at)
SELECT 'BANK-PC-' || LPAD(n::text, 3, '0'),
       COALESCE(CASE WHEN n = 1 THEN NULLIF(current_setting('fink.seed_pc_001_sha256', true), '') END,
                ENCODE(SHA256(CONVERT_TO('fink-seed-workstation-' || n, 'UTF8')), 'hex')),
       CASE WHEN n <= 8 THEN '등록' ELSE '해지' END,
       CASE WHEN n <= 8 THEN TIMESTAMP '2026-05-25 09:00:00' + (n - 1) * INTERVAL '10 minutes'
            ELSE TIMESTAMP '2026-11-20 18:00:00' + (n - 9) * INTERVAL '10 minutes' END
FROM GENERATE_SERIES(1, 10) AS pc(n)
ORDER BY n;

-- init.sql의 비밀번호 설정과 같은 회원을 사용한다. 기존 이체의 두 분개와 동결 상태를 확인한다.
CREATE TEMP TABLE seed_test_members ON COMMIT DROP AS
WITH pair_transfers AS (
    SELECT COUNT(DISTINCT t.request_id) FILTER (WHERE sender.member_id = 3009) AS transfers_3009_to_3508,
           COUNT(DISTINCT t.request_id) FILTER (WHERE sender.member_id = 3508) AS transfers_3508_to_3009
    FROM public.transfer AS t
    JOIN public.account AS sender USING (account_id)
    JOIN public.account AS recipient ON recipient.account_no = t.to_account_no
    JOIN public.ledger AS debit ON debit.tx_no = t.result_tx_no AND debit.account_id = sender.account_id
    JOIN public.ledger AS credit ON credit.account_id = recipient.account_id
         AND credit.entry_type = '이체입금' AND credit.occurred_at = debit.occurred_at
         AND credit.amount = debit.amount AND credit.counterparty_account_no = sender.account_no
    WHERE t.request_type = '이체' AND t.status = '완료' AND sender.member_id <> recipient.member_id
      AND sender.member_id IN (3009, 3508) AND recipient.member_id IN (3009, 3508)
)
SELECT a.member_id, a.account_no, p.transfers_3009_to_3508, p.transfers_3508_to_3009,
       (100000 + ((a.member_id * 7919) % 900000))::text AS pin,
       'f2000000-0000-0000-0000-' || LPAD(TO_HEX(a.member_id), 12, '0') AS device_uuid
FROM public.account AS a CROSS JOIN pair_transfers AS p
WHERE a.member_id IN (3009, 3508)
  AND p.transfers_3009_to_3508 + p.transfers_3508_to_3009 > 0
  AND (SELECT action FROM public.restriction AS r WHERE r.account_id = a.account_id
       ORDER BY registered_at DESC, restriction_id DESC LIMIT 1) IS DISTINCT FROM '동결';

CREATE EXTENSION IF NOT EXISTS pgcrypto;
INSERT INTO public.credential (member_id, pin_hash, failed_count)
SELECT member_id, crypt(pin, gen_salt('bf', 10)), 0 FROM seed_test_members ORDER BY member_id;
INSERT INTO public.device (member_id, device_uuid, created_at)
SELECT member_id, device_uuid, TIMESTAMP '2026-05-25 09:00:00'
FROM seed_test_members ORDER BY member_id;

-- 사건, 보고서 및 결재의 실제 시드 행을 사용해 행위자와 시각을 재현한다.
INSERT INTO public.audit (employee_id, member_id, action, target_type, target_key, success,
                          error_code, request_id, source_ip, method_name, created_at)
SELECT employee_id, member_id, action, target_type, target_key, success, error_code,
       'seed-audit-' || LPAD(ROW_NUMBER() OVER (
           ORDER BY occurred_at, action, target_key, employee_id, member_id, event_id
       )::text, 10, '0'), '192.0.2.10', method_name, occurred_at
FROM (
    SELECT p.event_id, p.actor_id AS employee_id, NULL::bigint AS member_id,
           CASE p.stage WHEN '검토중' THEN '사건 맡기' ELSE '소명 요청' END AS action,
           '사건' AS target_type, i.case_no AS target_key, true AS success,
           NULL::text AS error_code,
           CASE p.stage WHEN '검토중' THEN 'ReviewWorkflow.claim' ELSE 'ReviewWorkflow.request' END AS method_name,
           p.created_at AS occurred_at
    FROM public.progress AS p JOIN public.incident AS i USING (case_id)
    JOIN public.employee AS e ON e.employee_id = p.actor_id
    JOIN seed_case_workflow AS w ON w.case_id = i.case_id
    WHERE p.stage IN ('검토중', '소명요청', '재소명요청')
      AND (e.employee_no = 'TEST-001' OR w.member_id IN (SELECT member_id FROM seed_test_members))
    UNION ALL
    SELECT r.report_id, r.drafted_by, NULL, '보고서 올리기', '사건', i.case_no,
           true, NULL, 'ReviewWorkflow.submit', r.created_at
    FROM public.report AS r JOIN public.incident AS i USING (case_id)
    JOIN public.employee AS e ON e.employee_id = r.drafted_by
    JOIN seed_case_workflow AS w ON w.case_id = i.case_id
    WHERE e.employee_no = 'TEST-001' OR w.member_id IN (SELECT member_id FROM seed_test_members)
    UNION ALL
    SELECT d.decision_id, l.employee_id, NULL, '보고서 결재', '사건', i.case_no,
           true, NULL, 'ReviewWorkflow.decide', d.created_at
    FROM public.approval AS d JOIN public.approver AS l USING (line_id)
    JOIN public.report AS r USING (report_id) JOIN public.incident AS i USING (case_id)
    JOIN public.employee AS e ON e.employee_id = l.employee_id
    JOIN seed_case_workflow AS w ON w.case_id = i.case_id
    WHERE e.employee_no = 'TEST-011' OR w.member_id IN (SELECT member_id FROM seed_test_members)
    UNION ALL
    SELECT w.workstation_id, e.employee_id, NULL, 'PC 해지', 'PC', w.device_name,
           true, NULL, 'PcService.stop', w.created_at
    FROM public.workstation AS w CROSS JOIN public.employee AS e
    WHERE w.status = '해지' AND e.employee_no = 'TEST-011'
    UNION ALL
    SELECT w.workstation_id, e.employee_id, NULL, '로그인', 'PC', w.device_name,
           false, 'DEVICE_REVOKED', 'StaffAuthService.login', w.created_at + INTERVAL '1 minute'
    FROM public.workstation AS w CROSS JOIN public.employee AS e
    WHERE w.status = '해지' AND e.employee_no = 'TEST-001'
    UNION ALL
    SELECT x.explanation_id, NULL, x.member_id, '소명 제출', '소명', x.explanation_no,
           true, NULL, 'ExplanationService.submit', x.created_at
    FROM public.explanation AS x JOIN seed_test_members AS m USING (member_id)
    UNION ALL
    SELECT l.entry_id, NULL, m.member_id, '원장 조회', '계좌', m.account_no,
           true, NULL, 'TransferService.history', l.occurred_at + INTERVAL '1 minute'
    FROM seed_test_members AS m JOIN public.account AS a USING (member_id, account_no)
    JOIN public.ledger AS l USING (account_id)
) AS events;

DO $$
BEGIN
    IF (SELECT COUNT(*) FROM seed_test_members) <> 2
       OR (SELECT COUNT(*) FROM public.workstation WHERE status = '등록') <> 8
       OR (SELECT COUNT(*) FROM public.workstation WHERE status = '해지') <> 2
       OR EXISTS (SELECT 1 FROM public.workstation WHERE device_key_hash !~ '^[0-9a-f]{64}$')
       OR EXISTS (
           SELECT 1 FROM seed_test_members AS m
           LEFT JOIN public.credential AS c USING (member_id)
           LEFT JOIN public.device AS d USING (member_id)
           WHERE crypt(m.pin, c.pin_hash) IS DISTINCT FROM c.pin_hash
              OR c.member_id IS NULL OR d.device_uuid IS DISTINCT FROM m.device_uuid
       ) OR EXISTS (
           SELECT 1 FROM public.audit
           WHERE success IS DISTINCT FROM (error_code IS NULL)
              OR (employee_id IS NULL) = (member_id IS NULL)
       ) OR EXISTS (
           SELECT 1 FROM seed_test_members AS m
           WHERE (SELECT COUNT(DISTINCT workflow) FROM seed_case_workflow AS w
                  WHERE w.member_id = m.member_id) < 3 OR NOT EXISTS (
               SELECT 1 FROM public.audit AS a
               WHERE a.member_id = m.member_id AND a.action = '원장 조회'
           )
       ) OR EXISTS (
           SELECT 1 FROM seed_case_workflow AS w
           JOIN seed_test_members AS m USING (member_id)
           JOIN public.employee AS staff ON staff.employee_id = w.assignee_id
           JOIN public.employee AS lead ON lead.employee_id = w.lead_id
           WHERE staff.employee_no <> 'TEST-001' OR lead.employee_no <> 'TEST-011'
       ) THEN
        RAISE EXCEPTION 'Invalid workstation, audit or customer login fixture';
    END IF;
END $$;

-- 회원 로그인 PIN은 내부 시드와 같은 식 100000 + (member_id * 7919) % 900000을 사용한다.
SELECT member_id, account_no, device_uuid, transfers_3009_to_3508, transfers_3508_to_3009
FROM seed_test_members ORDER BY member_id;

DO $$ BEGIN
IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'fink_service_app') THEN
-- 비소유자·비슈퍼유저인 fink_service_app이 있을 때 소유자 역할로 권한을 설정합니다.
-- 서비스 테이블 5개에 조회·추가·수정·삭제 권한을 부여합니다. 외래 키 제약은 적용되며 TRUNCATE 권한은 부여하지 않습니다.

GRANT USAGE ON SCHEMA public TO fink_service_app;
REVOKE ALL ON public.account,public.ledger,public.restriction,public.transfer,public.incident,public.credential,public.device,public.audit,public.identity FROM fink_service_app;
GRANT SELECT,INSERT,UPDATE,DELETE ON public.account,public.ledger,public.restriction,public.transfer,public.incident,public.credential,public.device,public.audit,public.identity TO fink_service_app;
GRANT USAGE,SELECT ON SEQUENCE public.transfer_request_id_seq,public.incident_case_id_seq,public.device_device_id_seq,public.audit_log_id_seq,public.identity_identity_id_seq TO fink_service_app;
-- 시황 터미널: 직원 번호로 사번만 읽습니다(조회 전용).
GRANT SELECT ON public.role TO fink_service_app;
GRANT SELECT, INSERT ON public.report, public.approver, public.approval, public.verification TO fink_service_app;
GRANT UPDATE (status) ON public.report TO fink_service_app;
GRANT USAGE ON SEQUENCE public.report_report_id_seq, public.approver_line_id_seq,
    public.approval_decision_id_seq, public.verification_check_id_seq TO fink_service_app;
GRANT SELECT ON public.employee TO fink_service_app;

-- 직원 로그인과 PC 등록에 사용합니다.
GRANT SELECT ON public.role TO fink_service_app;                                -- 지금 직급 보기 (조회만)
GRANT SELECT, INSERT, UPDATE ON public.workstation TO fink_service_app;         -- PC 찾기·등록·해지 (줄을 지우지는 않음)
GRANT USAGE ON SEQUENCE public.workstation_workstation_id_seq TO fink_service_app;   -- PC 번호 매기기

-- 고객 소명 접수와 담당 직원 증빙 조회에 사용합니다.
GRANT SELECT, INSERT ON public.progress, public.explanation, public.evidence TO fink_service_app;
GRANT USAGE ON SEQUENCE public.progress_event_id_seq, public.explanation_explanation_id_seq, public.evidence_file_id_seq TO fink_service_app;
GRANT SELECT, INSERT ON public.notification TO fink_service_app;
GRANT UPDATE (read_at) ON public.notification TO fink_service_app;
GRANT USAGE ON SEQUENCE public.notification_notification_id_seq TO fink_service_app;
GRANT INSERT ON public.involvement TO fink_service_app;

ELSE RAISE NOTICE 'fink_service_app does not exist; permissions skipped'; END IF;
END $$;
COMMIT;

-- 정상 커밋 후 외부 테이블별 행 수를 조회합니다.
SELECT 'account' AS table_name, COUNT(*) FROM public.account
UNION ALL SELECT 'ledger', COUNT(*) FROM public.ledger
UNION ALL SELECT 'restriction', COUNT(*) FROM public.restriction
UNION ALL SELECT 'transfer', COUNT(*) FROM public.transfer
UNION ALL SELECT 'incident', COUNT(*) FROM public.incident
UNION ALL SELECT 'employee', COUNT(*) FROM public.employee
UNION ALL SELECT 'role', COUNT(*) FROM public.role
UNION ALL SELECT 'notification', COUNT(*) FROM public.notification
UNION ALL SELECT 'progress', COUNT(*) FROM public.progress
UNION ALL SELECT 'involvement', COUNT(*) FROM public.involvement
UNION ALL SELECT 'explanation', COUNT(*) FROM public.explanation
UNION ALL SELECT 'evidence', COUNT(*) FROM public.evidence
UNION ALL SELECT 'verification', COUNT(*) FROM public.verification
UNION ALL SELECT 'report', COUNT(*) FROM public.report
UNION ALL SELECT 'approver', COUNT(*) FROM public.approver
UNION ALL SELECT 'approval', COUNT(*) FROM public.approval
UNION ALL SELECT 'credential', COUNT(*) FROM public.credential
UNION ALL SELECT 'device', COUNT(*) FROM public.device
UNION ALL SELECT 'audit', COUNT(*) FROM public.audit
UNION ALL SELECT 'identity', COUNT(*) FROM public.identity
UNION ALL SELECT 'workstation', COUNT(*) FROM public.workstation;
