DO $$ BEGIN
 IF current_database()<>'fink_credit_dev' OR current_user<>'fink_credit_migrator' OR inet_server_port()<>15432 OR host(inet_server_addr())<>'127.0.0.1'
 OR NOT EXISTS(SELECT 1 FROM credit_guard.environment_marker WHERE singleton AND project_code='credit-extension-dev-v1') THEN RAISE EXCEPTION 'CREDIT_DATABASE_IDENTITY_REJECTED';END IF;
END $$;
-- The Python service has no database credentials. This function reads, never settles finance.
CREATE FUNCTION credit.analysis_snapshot(cid uuid,d date,cutoff timestamptz) RETURNS jsonb LANGUAGE sql STABLE SET search_path=pg_catalog,credit,pg_temp AS $$
 WITH c AS(SELECT * FROM credit.loan_contract WHERE contract_id=cid AND created_at<cutoff),
 days AS(SELECT c.*,g::date AS day,least((g::date+1)::timestamp AT TIME ZONE 'Asia/Seoul',cutoff) AS until
 FROM c CROSS JOIN LATERAL generate_series(greatest(c.start_date,(c.created_at AT TIME ZONE 'Asia/Seoul')::date,d-89)::timestamp,d::timestamp,interval '1 day') g),
 records AS(SELECT x.day,jsonb_build_object(
 'date',x.day,'limit',x.agreed_limit,
 'principal',coalesce((SELECT sum(l.debit-l.credit) FROM credit.journal_line l JOIN credit.journal j USING(journal_id)
 WHERE l.ledger_account_id=x.principal_ledger_account_id AND j.status='POSTED' AND j.occurred_at<x.until AND j.posted_at<x.until),0),
 'draw',coalesce((SELECT sum(amount) FROM credit.drawdown_operation WHERE contract_id=cid AND status='SUCCEEDED' AND operation_kind='DRAWDOWN' AND executed_at<x.until AND (executed_at AT TIME ZONE 'Asia/Seoul')::date=x.day),0),
 'repay',coalesce((SELECT sum(amount) FROM credit.drawdown_operation WHERE contract_id=cid AND status='SUCCEEDED' AND operation_kind='REPAYMENT' AND executed_at<x.until AND (executed_at AT TIME ZONE 'Asia/Seoul')::date=x.day),0),
 'draw_count',(SELECT count(*) FROM credit.drawdown_operation WHERE contract_id=cid AND status='SUCCEEDED' AND operation_kind='DRAWDOWN' AND executed_at<x.until AND (executed_at AT TIME ZONE 'Asia/Seoul')::date=x.day),
 'repay_count',(SELECT count(*) FROM credit.drawdown_operation WHERE contract_id=cid AND status='SUCCEEDED' AND operation_kind='REPAYMENT' AND executed_at<x.until AND (executed_at AT TIME ZONE 'Asia/Seoul')::date=x.day),
 'cash_in',coalesce((SELECT sum(l.credit) FROM credit.contract_payout p JOIN credit.journal_line l ON l.ledger_account_id=p.deposit_ledger_account_id JOIN credit.journal j USING(journal_id)
 WHERE p.contract_id=cid AND j.status='POSTED' AND j.occurred_at<x.until AND j.posted_at<x.until AND (j.occurred_at AT TIME ZONE 'Asia/Seoul')::date=x.day),0),
 'cash_out',coalesce((SELECT sum(l.debit) FROM credit.contract_payout p JOIN credit.journal_line l ON l.ledger_account_id=p.deposit_ledger_account_id JOIN credit.journal j USING(journal_id)
 WHERE p.contract_id=cid AND j.status='POSTED' AND j.occurred_at<x.until AND j.posted_at<x.until AND (j.occurred_at AT TIME ZONE 'Asia/Seoul')::date=x.day),0),
 'interest_charged',coalesce((SELECT sum(normal_due+overdue_due) FROM credit.interest_invoice WHERE contract_id=cid AND finalized_at<x.until AND (finalized_at AT TIME ZONE 'Asia/Seoul')::date=x.day),0),
 'interest_paid',coalesce((SELECT sum(normal_paid+overdue_paid) FROM credit.finance_payment WHERE contract_id=cid AND status='SUCCEEDED' AND executed_at<x.until AND (executed_at AT TIME ZONE 'Asia/Seoul')::date=x.day),0),
 'unpaid_interest',coalesce((SELECT sum(i.normal_due+i.overdue_due-coalesce((SELECT sum(a.normal_paid+a.overdue_paid) FROM credit.invoice_allocation a JOIN credit.finance_payment p USING(payment_id) WHERE a.invoice_id=i.invoice_id AND p.status='SUCCEEDED' AND p.executed_at<x.until),0)) FROM credit.interest_invoice i WHERE i.contract_id=cid AND i.finalized_at<x.until),0),
 'overdue',EXISTS(SELECT 1 FROM credit.interest_invoice i LEFT JOIN credit.invoice_review r ON r.invoice_id=i.invoice_id AND r.recorded_at<x.until
 WHERE i.contract_id=cid AND i.finalized_at<x.until AND(i.collection_state='READY' OR r.invoice_id IS NOT NULL)
 AND coalesce(r.revised_due,i.due_date)<x.day AND i.normal_due+i.overdue_due>coalesce((SELECT sum(a.normal_paid+a.overdue_paid) FROM credit.invoice_allocation a JOIN credit.finance_payment p USING(payment_id) WHERE a.invoice_id=i.invoice_id AND p.status='SUCCEEDED' AND p.executed_at<x.until),0))
 OR(x.day>coalesce((SELECT max(new_maturity) FROM credit.contract_extension WHERE contract_id=cid AND status='APPLIED' AND applied_at<x.until),x.maturity_date)
 AND coalesce((SELECT sum(l.debit-l.credit) FROM credit.journal_line l JOIN credit.journal j USING(journal_id) WHERE l.ledger_account_id=x.principal_ledger_account_id AND j.status='POSTED' AND j.occurred_at<x.until AND j.posted_at<x.until),0)>0)
 ) AS row FROM days x)
 SELECT jsonb_build_object('contract_id',cid,'as_of',d,'maturity',coalesce((SELECT max(new_maturity) FROM credit.contract_extension WHERE contract_id=cid AND status='APPLIED' AND applied_at<cutoff),(SELECT maturity_date FROM c)),
 'current_overdue',coalesce((SELECT(row->>'overdue')::boolean FROM records ORDER BY day DESC LIMIT 1),false),
 'records',coalesce((SELECT jsonb_agg(row ORDER BY day) FROM records),'[]'::jsonb),
 'context',jsonb_build_object('next_scheduled_payment_date',(SELECT CASE WHEN extract(day FROM d)<=payment_day THEN date_trunc('month',d)::date+payment_day-1 ELSE (date_trunc('month',d)+interval '1 month')::date+payment_day-1 END FROM c),
 'scheduled_amount_status','UNCONFIRMED_UNLESS_EXISTING_INVOICE','cash_flow_scope','INDEPENDENT_TEST_ACCOUNT; LOAN_PAYMENTS_INTERNAL; OTHER_PURPOSE_UNKNOWN','observed_until',cutoff))
$$;
CREATE TABLE credit.analysis_job(
 job_id uuid PRIMARY KEY DEFAULT gen_random_uuid(),member_id uuid NOT NULL REFERENCES credit.test_member(member_id),contract_id uuid NOT NULL REFERENCES credit.loan_contract(contract_id),
 as_of date NOT NULL,cutoff timestamptz NOT NULL,request_key text NOT NULL CHECK(request_key ~ '^[A-Za-z0-9._:-]{1,128}$'),
 snapshot jsonb NOT NULL,status text NOT NULL DEFAULT 'PENDING' CHECK(status IN('PENDING','RUNNING','SUCCEEDED','FAILED')),
 attempts integer NOT NULL DEFAULT 0 CHECK(attempts BETWEEN 0 AND 3),lease_token uuid,lease_until timestamptz,
 result jsonb,model_version text,band text,error_code text,created_at timestamptz NOT NULL DEFAULT clock_timestamp(),completed_at timestamptz,
 UNIQUE(member_id,request_key),CHECK((status='SUCCEEDED')=(result IS NOT NULL)),CHECK(result IS NULL OR result->>'contract_id'=contract_id::text)
);
CREATE INDEX ix_analysis_contract ON credit.analysis_job(contract_id,created_at DESC);
CREATE FUNCTION credit.create_analysis(actor uuid,cid uuid,d date,k text) RETURNS SETOF credit.analysis_job LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
DECLARE c credit.loan_contract%ROWTYPE;j credit.analysis_job%ROWTYPE;t timestamptz:=clock_timestamp();
BEGIN
 SELECT * INTO c FROM credit.loan_contract WHERE contract_id=cid;
 IF c.member_id IS DISTINCT FROM actor THEN RAISE EXCEPTION 'CREDIT_FORBIDDEN';END IF;
 IF d IS NULL OR d>(t AT TIME ZONE 'Asia/Seoul')::date OR d<greatest(c.start_date,(c.created_at AT TIME ZONE 'Asia/Seoul')::date) THEN RAISE EXCEPTION 'CREDIT_INVALID_INPUT';END IF;
 INSERT INTO credit.analysis_job(member_id,contract_id,as_of,cutoff,request_key,snapshot) VALUES(actor,cid,d,least(t,(d+1)::timestamp AT TIME ZONE 'Asia/Seoul'),k,credit.analysis_snapshot(cid,d,least(t,(d+1)::timestamp AT TIME ZONE 'Asia/Seoul'))) ON CONFLICT(member_id,request_key) DO NOTHING;
 SELECT * INTO j FROM credit.analysis_job WHERE member_id=actor AND request_key=k;
 IF j.contract_id<>cid OR j.as_of<>d THEN RAISE EXCEPTION 'CREDIT_IDEMPOTENCY_CONFLICT';END IF;RETURN NEXT j;
END $$;
CREATE FUNCTION credit.claim_analysis(jid uuid,tok uuid) RETURNS boolean LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
BEGIN
 UPDATE credit.analysis_job SET status='RUNNING',attempts=attempts+1,lease_token=tok,lease_until=clock_timestamp()+interval '60 seconds',error_code=NULL
 WHERE job_id=jid AND status<>'SUCCEEDED' AND attempts<3 AND(status<>'RUNNING' OR lease_until<clock_timestamp());RETURN FOUND;
END $$;
CREATE FUNCTION credit.finish_analysis(jid uuid,tok uuid,answer jsonb,err text) RETURNS void LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
DECLARE j credit.analysis_job%ROWTYPE;
BEGIN
 SELECT * INTO j FROM credit.analysis_job WHERE job_id=jid FOR UPDATE;
 IF j.status='SUCCEEDED' THEN RETURN;END IF;
 IF j.status<>'RUNNING' OR j.lease_token IS DISTINCT FROM tok THEN RAISE EXCEPTION 'CREDIT_ANALYSIS_LEASE_LOST';END IF;
 IF err IS NOT NULL AND err !~ '^[A-Z0-9_]{1,80}$' THEN RAISE EXCEPTION 'CREDIT_INVALID_INPUT';END IF;
 IF answer IS NOT NULL AND(answer->>'band' IS NULL OR answer->>'contract_id' IS DISTINCT FROM j.contract_id::text OR answer->>'as_of' IS DISTINCT FROM j.as_of::text
 OR answer->>'band' NOT IN('LOW','MEDIUM','HIGH','INSUFFICIENT','CURRENT_OVERDUE') OR length(coalesce(answer->>'model_version','')) NOT BETWEEN 1 AND 128
 OR(answer->>'score' IS NOT NULL AND (answer->>'score')::numeric NOT BETWEEN 0 AND 1)) THEN RAISE EXCEPTION 'CREDIT_ANALYSIS_RESULT_REJECTED';END IF;
 UPDATE credit.analysis_job SET status=CASE WHEN answer IS NULL THEN 'FAILED' ELSE 'SUCCEEDED' END,
 result=CASE WHEN answer IS NULL THEN NULL ELSE jsonb_set(answer,'{analysis_id}',to_jsonb(jid::text)) END,model_version=answer->>'model_version',band=answer->>'band',
 error_code=CASE WHEN answer IS NULL THEN left(coalesce(err,'ANALYSIS_FAILED'),80) END,completed_at=clock_timestamp() WHERE job_id=jid;
END $$;
REVOKE ALL ON credit.analysis_job FROM PUBLIC,fink_credit_app;GRANT SELECT ON credit.analysis_job TO fink_credit_app;
REVOKE ALL ON FUNCTION credit.analysis_snapshot(uuid,date,timestamptz),credit.create_analysis(uuid,uuid,date,text),credit.claim_analysis(uuid,uuid),credit.finish_analysis(uuid,uuid,jsonb,text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION credit.create_analysis(uuid,uuid,date,text),credit.claim_analysis(uuid,uuid),credit.finish_analysis(uuid,uuid,jsonb,text) TO fink_credit_app;
