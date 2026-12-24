BEGIN;

CREATE TABLE IF NOT EXISTS public.transfer_intent (
    request_no varchar(30) PRIMARY KEY REFERENCES public.transfer(request_no),
    member_id bigint NOT NULL,
    deposit_reference varchar(100),
    attempts bigint NOT NULL DEFAULT 1 CHECK (attempts > 0),
    rejection varchar(40),
    dispatch_stage varchar(20) CHECK (dispatch_stage IN ('NOT_SENT', 'POSSIBLY_SENT')),
    fds_failure varchar(40),
    CHECK (fds_failure IS NULL OR dispatch_stage IS NOT DISTINCT FROM 'NOT_SENT')
);

ALTER TABLE public.transfer_intent DROP CONSTRAINT IF EXISTS transfer_intent_fds_failure_check;
ALTER TABLE public.transfer_intent ADD CONSTRAINT transfer_intent_fds_failure_check
    CHECK (fds_failure IN ('FDS_PENDING', 'FDS_UNAVAILABLE', 'FDS_HELD'));

GRANT SELECT ON public.transfer_intent TO fink_service_app;
GRANT INSERT (request_no, member_id, deposit_reference, dispatch_stage)
    ON public.transfer_intent TO fink_service_app;
GRANT UPDATE (dispatch_stage, attempts, rejection, fds_failure)
    ON public.transfer_intent TO fink_service_app;

COMMIT;
