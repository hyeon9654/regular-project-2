-- 기존 외부 DB(fink_service)에 스키마 소유자 또는 관리자 계정으로 실행한다.
BEGIN;

GRANT SELECT, INSERT ON public.notification TO fink_service_app;
GRANT UPDATE (read_at) ON public.notification TO fink_service_app;
GRANT USAGE ON SEQUENCE public.notification_notification_id_seq TO fink_service_app;
GRANT INSERT ON public.involvement TO fink_service_app;

COMMIT;
