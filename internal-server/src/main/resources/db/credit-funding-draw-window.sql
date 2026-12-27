-- 인출 : 제한 상태를 확인한 뒤 계좌 비밀번호를 넣을 때까지의 시간을 60초에서 180초로 늘린다 .
-- credit-funding.sql 을 적용한 DB 에 한 번 더 실행한다 ( 여러 번 실행해도 결과는 같다 ) .
-- 계좌 동결 · 소유자 · 비밀번호 인증은 인출하는 순간 은행이 다시 확인하므로 그대로다 . 자동 이자 납부의 60초도 그대로다 .
BEGIN;
DO $$ BEGIN
 IF to_regprocedure('public.credit_lock_funding(uuid)') IS NULL THEN RAISE EXCEPTION 'CREDIT_FUNDING_NOT_INSTALLED';END IF;
END $$;
CREATE OR REPLACE FUNCTION public.credit_lock_funding(op uuid) RETURNS SETOF public.credit_funding_authorization LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,pg_temp AS $$
DECLARE a public.credit_funding_authorization%ROWTYPE;d public.credit_account_delegation%ROWTYPE;
BEGIN
 IF current_setting('transaction_isolation')<>'serializable' THEN RAISE EXCEPTION 'CREDIT_SERIALIZABLE_REQUIRED';END IF;
 PERFORM pg_advisory_xact_lock(hashtextextended(op::text,713));
 SELECT * INTO a FROM public.credit_funding_authorization WHERE operation_id=op;
 IF a.operation_id IS NULL THEN RAISE EXCEPTION 'CREDIT_APPROVAL_UNTRUSTED';END IF;
 PERFORM account_id FROM public.account WHERE account_id=a.account_id AND member_id=a.member_id FOR UPDATE;
 IF NOT FOUND THEN RAISE EXCEPTION 'CREDIT_OWNER_MISMATCH';END IF;
 IF coalesce((SELECT withdrawn FROM public.profile WHERE member_id=a.member_id ORDER BY version DESC,profile_id DESC LIMIT 1),true) THEN RAISE EXCEPTION 'CREDIT_MEMBER_UNAVAILABLE';END IF;
 SELECT * INTO d FROM public.credit_account_delegation WHERE operation_id=op FOR UPDATE;
 IF a.expires_at<=clock_timestamp() THEN RAISE EXCEPTION 'CREDIT_AUTH_UNTRUSTED';END IF;
 IF a.kind='AUTO_INTEREST' THEN
  IF NOT public.credit_mandate_valid(a.operation_id) THEN RAISE EXCEPTION 'CREDIT_MANDATE_REQUIRED';END IF;
 ELSE
  IF d.operation_id IS NULL OR d.consumed_tx_no IS NOT NULL OR d.expires_at<=clock_timestamp()
  OR NOT EXISTS(SELECT 1 FROM public.credit_account_lifecycle WHERE account_id=a.account_id AND state='ACTIVE' AND credential_version=d.credential_version) THEN RAISE EXCEPTION 'CREDIT_AUTH_UNTRUSTED';END IF;
 END IF;
 IF a.kind='DRAW' AND (to_timestamp((a.payload->>'observedEpoch')::bigint)>clock_timestamp() OR clock_timestamp()-to_timestamp((a.payload->>'observedEpoch')::bigint)>=interval '180 seconds') THEN RAISE EXCEPTION 'CREDIT_RESTRICTION_STALE';END IF;
 RETURN NEXT a;
END $$;
COMMIT;
