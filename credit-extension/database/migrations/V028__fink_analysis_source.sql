DO $$ BEGIN
 IF current_database()<>'fink_credit_dev' OR current_user<>'fink_credit_migrator' OR inet_server_port()<>15432
 OR host(inet_server_addr())<>'127.0.0.1' OR NOT EXISTS(SELECT 1 FROM credit_guard.environment_marker WHERE singleton AND project_code='credit-extension-dev-v1')
 THEN RAISE EXCEPTION 'CREDIT_DATABASE_IDENTITY_REJECTED';END IF;
END $$;
ALTER TABLE credit.analysis_job DROP CONSTRAINT analysis_job_member_id_fkey;
ALTER TABLE credit.analysis_job ADD FOREIGN KEY(member_id) REFERENCES credit.party(party_id);
ALTER FUNCTION credit.analysis_snapshot(uuid,date,timestamptz) RENAME TO analysis_snapshot_before_fink;
CREATE FUNCTION credit.analysis_snapshot(cid uuid,d date,cutoff timestamptz) RETURNS jsonb
LANGUAGE plpgsql STABLE SET search_path=pg_catalog,credit,pg_temp AS $$
DECLARE answer jsonb;records jsonb;
BEGIN
 answer:=credit.analysis_snapshot_before_fink(cid,d,cutoff);
 IF NOT EXISTS(SELECT 1 FROM credit.loan_contract c JOIN credit.party p ON p.party_id=c.member_id WHERE c.contract_id=cid AND p.source='FINK') THEN RETURN answer;END IF;
 SELECT coalesce(jsonb_agg(row ORDER BY day),'[]'::jsonb) INTO records FROM (
 SELECT x.value->>'date' AS day,x.value||jsonb_build_object(
 'cash_in',NULL,'cash_out',NULL,
 'overdue',EXISTS(SELECT 1 FROM credit.interest_invoice i LEFT JOIN credit.invoice_review r ON r.invoice_id=i.invoice_id AND r.recorded_at<least(cutoff,((x.value->>'date')::date+1)::timestamp AT TIME ZONE 'Asia/Seoul')
 WHERE i.contract_id=cid AND i.finalized_at<least(cutoff,((x.value->>'date')::date+1)::timestamp AT TIME ZONE 'Asia/Seoul')
 AND(i.collection_state='READY' OR r.invoice_id IS NOT NULL) AND coalesce(r.revised_due,i.due_date)<(x.value->>'date')::date
 AND i.normal_due+i.overdue_due>coalesce((SELECT sum(a.normal_paid+a.overdue_paid) FROM credit.fink_invoice_allocation a JOIN credit.fink_booking b USING(intent_id) WHERE a.invoice_id=i.invoice_id AND b.booked_at<least(cutoff,((x.value->>'date')::date+1)::timestamp AT TIME ZONE 'Asia/Seoul')),0))
 OR((x.value->>'date')::date>coalesce((SELECT max(new_maturity) FROM credit.contract_extension WHERE contract_id=cid AND status='APPLIED' AND applied_at<least(cutoff,((x.value->>'date')::date+1)::timestamp AT TIME ZONE 'Asia/Seoul')),(SELECT maturity_date FROM credit.loan_contract WHERE contract_id=cid)) AND(x.value->>'principal')::numeric>0),
 'draw',coalesce((SELECT sum(b.borrowed) FROM credit.fink_booking b WHERE b.contract_id=cid AND b.state='SUCCEEDED' AND b.booked_at<least(cutoff,((x.value->>'date')::date+1)::timestamp AT TIME ZONE 'Asia/Seoul') AND (b.booked_at AT TIME ZONE 'Asia/Seoul')::date=(x.value->>'date')::date),0),
 'repay',coalesce((SELECT sum(b.principal_paid) FROM credit.fink_booking b WHERE b.contract_id=cid AND b.state='SUCCEEDED' AND b.booked_at<cutoff AND (b.booked_at AT TIME ZONE 'Asia/Seoul')::date=(x.value->>'date')::date),0),
 'draw_count',(SELECT count(*) FROM credit.fink_booking b WHERE b.contract_id=cid AND b.state='SUCCEEDED' AND b.borrowed>0 AND b.booked_at<cutoff AND (b.booked_at AT TIME ZONE 'Asia/Seoul')::date=(x.value->>'date')::date),
 'repay_count',(SELECT count(*) FROM credit.fink_booking b WHERE b.contract_id=cid AND b.state='SUCCEEDED' AND b.principal_paid>0 AND b.booked_at<cutoff AND (b.booked_at AT TIME ZONE 'Asia/Seoul')::date=(x.value->>'date')::date),
 'interest_paid',coalesce((SELECT sum(b.normal_paid+b.overdue_paid) FROM credit.fink_booking b WHERE b.contract_id=cid AND b.state='SUCCEEDED' AND b.booked_at<cutoff AND (b.booked_at AT TIME ZONE 'Asia/Seoul')::date=(x.value->>'date')::date),0),
 'unpaid_interest',coalesce((SELECT sum(i.normal_due+i.overdue_due-coalesce((SELECT sum(a.normal_paid+a.overdue_paid) FROM credit.fink_invoice_allocation a JOIN credit.fink_booking b USING(intent_id) WHERE a.invoice_id=i.invoice_id AND b.booked_at<least(cutoff,((x.value->>'date')::date+1)::timestamp AT TIME ZONE 'Asia/Seoul')),0)) FROM credit.interest_invoice i WHERE i.contract_id=cid AND i.finalized_at<least(cutoff,((x.value->>'date')::date+1)::timestamp AT TIME ZONE 'Asia/Seoul')),0)
 ) AS row FROM jsonb_array_elements(answer->'records') x
 ) z;
 -- Full external account flows are not available through the current trusted bank snapshot.
 -- Do not turn unobserved income/outgo into zero-valued model inputs.
 answer:=jsonb_set(jsonb_set(answer,'{records}',records),'{current_overdue}',to_jsonb(coalesce((records->-1->>'overdue')::boolean,false)));
 RETURN jsonb_set(answer,'{context}',(answer->'context')||jsonb_build_object('cash_flow_scope','FINK_EXTERNAL_ACCOUNT_FLOWS_UNAVAILABLE','data_sufficiency_reason',CASE WHEN jsonb_array_length(records)<60 THEN 'INSUFFICIENT_HISTORY' ELSE 'EXTERNAL_CASHFLOW_UNAVAILABLE' END));
END $$;
REVOKE ALL ON FUNCTION credit.analysis_snapshot_before_fink(uuid,date,timestamptz) FROM PUBLIC,fink_credit_app;
REVOKE ALL ON FUNCTION credit.analysis_snapshot(uuid,date,timestamptz) FROM PUBLIC,fink_credit_app;
