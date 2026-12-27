\set ON_ERROR_STOP on

-- Run interactively as an authorized DB operator. The app role cannot issue approvals.
-- Pass member_id, account_id and amount with psql -v. The reference is shown once.
WITH target AS MATERIALIZED (
    SELECT member_id, account_id
    FROM public.account
    WHERE member_id = :'member_id'::bigint AND account_id = :'account_id'::bigint
      AND :'amount' ~ '^[1-9][0-9]{0,17}$'
), token AS MATERIALIZED (
    SELECT encode(public.gen_random_bytes(16), 'hex') AS reference
    FROM target
), issued AS (
    INSERT INTO public.educational_deposit_approval (reference_hash, member_id, account_id, amount, expires_at)
    SELECT public.digest(t.reference, 'sha256'), a.member_id, a.account_id,
           :'amount'::numeric, clock_timestamp() + interval '15 minutes'
    FROM token t CROSS JOIN target a
    RETURNING reference_hash, expires_at
)
SELECT t.reference AS "depositReference", i.expires_at
FROM token t JOIN issued i ON i.reference_hash = public.digest(t.reference, 'sha256');
