-- evidence 의 서류 위치를 실제 파일로 바꾸기 ( DB1 fink_service , mapping.csv 가 있는 폴더에서 실행 )
-- 연습 : psql -v finish=ROLLBACK -f update_evidence.sql     실제 : psql -v finish=COMMIT -f update_evidence.sql
-- 이미 바뀐 줄은 그대로 두므로 여러 번 실행해도 된다. 하나라도 맞지 않으면 전부 취소된다.
\set ON_ERROR_STOP on
SET client_encoding = 'UTF8';
BEGIN;
CREATE TEMP TABLE mapping (
    file_id bigint PRIMARY KEY, explanation_id bigint, explanation_no text, case_no text, employee_no text, file_name text,
    scenario text, expected text, old_storage_key text UNIQUE, new_storage_key text UNIQUE, size bigint, sha256 text
) ON COMMIT DROP;
\copy mapping FROM 'mapping.csv' WITH (FORMAT csv, HEADER true, ENCODING 'UTF8')

-- 1. 바꾸기 전 확인
DO $$
DECLARE wrong bigint;
BEGIN
    SELECT count(*) INTO wrong FROM mapping
     WHERE new_storage_key !~ '^explanation/[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}$' OR old_storage_key NOT LIKE 'fixtures/fds/%';
    IF wrong > 0 THEN RAISE EXCEPTION '저장 키 모양이 틀린 줄 %개', wrong; END IF;
    SELECT count(*) INTO wrong FROM mapping m
      LEFT JOIN public.evidence e ON e.file_id = m.file_id AND e.explanation_id = m.explanation_id AND e.file_name = m.file_name
           AND e.storage_key IN (m.old_storage_key, m.new_storage_key)
      LEFT JOIN public.explanation x ON x.explanation_id = e.explanation_id
      LEFT JOIN public.incident i ON i.case_id = x.case_id AND i.case_no = m.case_no
      LEFT JOIN public.employee em ON em.employee_id = i.assignee_id AND em.employee_no = m.employee_no
     WHERE em.employee_id IS NULL;
    IF wrong > 0 THEN RAISE EXCEPTION '운영 DB 와 맞지 않는 줄 %개 ( 담당 계정 · 소명 · 파일 이름 · 지금 위치 확인 )', wrong; END IF;
END $$;

SELECT m.employee_no, m.scenario, count(DISTINCT m.explanation_id) AS explanations, count(*) AS files,
       count(*) FILTER (WHERE e.storage_key = m.old_storage_key) AS to_change
FROM mapping m JOIN public.evidence e USING (file_id) GROUP BY 1, 2 ORDER BY 1, 2;

-- 2. 위치 칸만 바꾸기
UPDATE public.evidence e SET storage_key = m.new_storage_key
FROM mapping m WHERE e.file_id = m.file_id AND e.storage_key = m.old_storage_key;

-- 3. 바꾼 뒤 확인
DO $$
BEGIN
    IF (SELECT count(*) FROM mapping) <> (SELECT count(*) FROM mapping m JOIN public.evidence e
            ON e.file_id = m.file_id AND e.storage_key = m.new_storage_key) THEN
        RAISE EXCEPTION '바뀐 줄 수가 맞지 않음';
    END IF;
END $$;
:finish;
