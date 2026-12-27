-- update_evidence.sql 로 바꾼 서류 위치를 원래대로 ( DB1 fink_service , mapping.csv 가 있는 폴더에서 실행 )
-- install_files.sh undo 가 실행한다 ( 직접 쓰려면 psql -v finish=COMMIT -f rollback.sql )
\set ON_ERROR_STOP on
SET client_encoding = 'UTF8';
BEGIN;
CREATE TEMP TABLE mapping (
    file_id bigint PRIMARY KEY, explanation_id bigint, explanation_no text, case_no text, employee_no text, file_name text,
    scenario text, expected text, old_storage_key text UNIQUE, new_storage_key text UNIQUE, size bigint, sha256 text
) ON COMMIT DROP;
\copy mapping FROM 'mapping.csv' WITH (FORMAT csv, HEADER true, ENCODING 'UTF8')
UPDATE public.evidence e SET storage_key = m.old_storage_key
FROM mapping m WHERE e.file_id = m.file_id AND e.storage_key = m.new_storage_key;
:finish;
