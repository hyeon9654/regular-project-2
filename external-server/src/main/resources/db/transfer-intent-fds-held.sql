-- 기존 transfer_intent를 사용하는 DB1에 서버 배포 전에 적용한다.
BEGIN;
ALTER TABLE public.transfer_intent DROP CONSTRAINT IF EXISTS transfer_intent_fds_failure_check;
ALTER TABLE public.transfer_intent ADD CONSTRAINT transfer_intent_fds_failure_check
    CHECK (fds_failure IN ('FDS_PENDING', 'FDS_UNAVAILABLE', 'FDS_HELD'));
COMMIT;
