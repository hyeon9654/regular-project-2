-- 교육용 입금의 승인 기록을 서버2가 직접 만드는 함수. ledger-transfer-write.sql 다음에 DB2 관리자 권한으로 한 번 실행한다.
-- 표와 기존 권한은 바꾸지 않는다. 원장 앱은 여전히 승인 표에 직접 쓸 수 없고, 이 함수로 한 건씩만 만들 수 있다.
-- 운영자가 만든 승인과 구분된다: issued_by 가 원장 앱 계정이고, 원장 요청 연결의 승인번호가 srv- 로 시작한다.
BEGIN;

CREATE OR REPLACE FUNCTION public.issue_educational_deposit_approval(
    p_member_id bigint, p_account_id bigint, p_amount numeric)
RETURNS text
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, pg_temp
AS $$
DECLARE
    v_reference text;
BEGIN
    IF p_amount IS NULL OR p_amount < 1 OR p_amount > 999999999999999999 OR p_amount <> trunc(p_amount) THEN
        RAISE EXCEPTION 'invalid educational deposit amount' USING ERRCODE = '22023';
    END IF;
    PERFORM 1 FROM public.account WHERE account_id = p_account_id AND member_id = p_member_id;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'account is not owned by the member' USING ERRCODE = '42501';
    END IF;
    v_reference := 'srv-' || encode(public.gen_random_bytes(16), 'hex');
    INSERT INTO public.educational_deposit_approval (reference_hash, member_id, account_id, amount, expires_at)
    VALUES (public.digest(v_reference, 'sha256'), p_member_id, p_account_id, p_amount,
            clock_timestamp() + interval '1 minute');
    RETURN v_reference;
END
$$;

REVOKE ALL ON FUNCTION public.issue_educational_deposit_approval(bigint, bigint, numeric) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.issue_educational_deposit_approval(bigint, bigint, numeric) TO fink_ledger_app;

COMMIT;
