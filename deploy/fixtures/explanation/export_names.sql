-- 계좌 주인 이름 뽑기 ( DB2 fink_ledger , 읽기만 , 모두 가상 회원 )
-- 쓰는 법 : psql -d fink_ledger -f export_names.sql > names.csv
\set ON_ERROR_STOP on
\set QUIET on
\pset format csv
\pset tuples_only off
SELECT a.account_no, m.name FROM public.account a JOIN public.member m USING (member_id) ORDER BY a.account_no;
