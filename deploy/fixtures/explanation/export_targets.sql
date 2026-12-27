-- 대상 뽑기 ( DB1 fink_service , 읽기만 ) : 계정에 배정됐고 지금 단계가 소명도착이라 직원이 검토할 수 있는 소명
-- 쓰는 법 : psql -d fink_service -v staff="'TEST-002','MASTER-001'" -f export_targets.sql > targets.csv
\set ON_ERROR_STOP on
\set QUIET on
\pset format csv
\pset tuples_only off
WITH target AS (
    SELECT i.case_id, i.case_no, i.request_id, em.employee_no
    FROM public.incident i
    JOIN public.employee em ON em.employee_id = i.assignee_id
    WHERE em.employee_no IN (:staff)
      AND (SELECT stage FROM public.progress WHERE case_id = i.case_id
           ORDER BY created_at DESC, event_id DESC LIMIT 1) = '소명도착'
)
SELECT c.employee_no, c.case_no, x.explanation_id, x.explanation_no, x.relationship, x.narrative,
       t.request_no, t.request_type, t.amount, to_char(t.created_at, 'YYYY-MM-DD HH24:MI') AS requested_at,
       a.account_no AS from_account, t.to_account_no AS to_account,
       e.file_id, e.file_name, e.storage_key
FROM target c
JOIN public.explanation x USING (case_id)
JOIN public.evidence e USING (explanation_id)
JOIN public.transfer t USING (request_id)
JOIN public.account a USING (account_id)
WHERE e.storage_key LIKE 'fixtures/%'          -- 이미 실제 파일이 연결된 서류는 건드리지 않는다
ORDER BY c.employee_no, x.explanation_id DESC, e.file_id;
