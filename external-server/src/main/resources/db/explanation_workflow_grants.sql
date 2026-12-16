GRANT SELECT ON public.role TO fink_service_app;
GRANT SELECT, INSERT ON public.report, public.approver, public.approval, public.verification TO fink_service_app;
GRANT UPDATE (status) ON public.report TO fink_service_app;
GRANT USAGE ON SEQUENCE public.report_report_id_seq, public.approver_line_id_seq,
    public.approval_decision_id_seq, public.verification_check_id_seq TO fink_service_app;
