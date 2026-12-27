DO $$ BEGIN
 IF current_database()<>'fink_credit_dev' OR current_user<>'fink_credit_migrator' OR inet_server_port()<>15432 OR host(inet_server_addr())<>'127.0.0.1'
 OR NOT EXISTS(SELECT 1 FROM credit_guard.environment_marker WHERE singleton AND project_code='credit-extension-dev-v1') THEN RAISE EXCEPTION 'CREDIT_DATABASE_IDENTITY_REJECTED';END IF;
END $$;
ALTER TABLE credit.finance_job DROP CONSTRAINT finance_job_job_type_check;
ALTER TABLE credit.finance_job ADD CHECK(job_type IN('DAILY','RECOVER','AUTO','STATE'));
CREATE OR REPLACE FUNCTION credit.require_finance_ready(cid uuid) RETURNS void LANGUAGE plpgsql AS $$
DECLARE c credit.loan_contract%ROWTYPE;last_d date:=((clock_timestamp() AT TIME ZONE 'Asia/Seoul')::date-1);final_d date;
BEGIN
 SELECT * INTO c FROM credit.loan_contract WHERE contract_id=cid;
 SELECT least(last_d,coalesce((SELECT requested_date FROM credit.contract_closure WHERE contract_id=cid),last_d)) INTO last_d;
 IF EXISTS(SELECT 1 FROM generate_series(c.start_date::timestamp,last_d::timestamp,interval '1 day') g WHERE NOT EXISTS(SELECT 1 FROM credit.daily_interest i WHERE i.contract_id=cid AND i.business_date=g::date)) THEN RAISE EXCEPTION 'CREDIT_BILLING_BLOCKED';END IF;
 IF EXISTS(SELECT 1 FROM generate_series(c.start_date::timestamp,last_d::timestamp,interval '1 day') g WHERE extract(day FROM g)=c.payment_day AND g::date>c.start_date AND NOT EXISTS(SELECT 1 FROM credit.interest_invoice i WHERE i.contract_id=cid AND i.due_date=g::date)) THEN RAISE EXCEPTION 'CREDIT_BILLING_BLOCKED';END IF;
 final_d:=credit.effective_maturity(cid)+1;
 IF final_d<=last_d+1 AND NOT EXISTS(SELECT 1 FROM credit.interest_invoice WHERE contract_id=cid AND due_date=final_d) THEN RAISE EXCEPTION 'CREDIT_BILLING_BLOCKED';END IF;
END $$;
ALTER FUNCTION credit.execute_drawdown(uuid) RENAME TO execute_drawdown_v013;
REVOKE ALL ON FUNCTION credit.execute_drawdown_v013(uuid) FROM PUBLIC,fink_credit_app;
CREATE FUNCTION credit.execute_drawdown(oid uuid) RETURNS SETOF credit.drawdown_operation LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
DECLARE o credit.drawdown_operation%ROWTYPE;c credit.loan_contract%ROWTYPE;
BEGIN
 SELECT * INTO o FROM credit.drawdown_operation WHERE operation_id=oid FOR UPDATE;
 SELECT * INTO c FROM credit.loan_contract WHERE contract_id=o.contract_id FOR UPDATE;
 IF c.member_id IS DISTINCT FROM o.member_id THEN RAISE EXCEPTION 'CREDIT_CONTRACT_OWNER_MISMATCH';END IF;
 IF EXISTS(SELECT 1 FROM credit.finance_enrollment WHERE contract_id=c.contract_id) AND EXISTS(SELECT 1 FROM credit.invoice_balance WHERE contract_id=c.contract_id AND NOT collection_authorized AND normal_unpaid+overdue_unpaid>0)
 THEN RAISE EXCEPTION 'CREDIT_BILLING_REVIEW_REQUIRED';END IF;
 RETURN QUERY SELECT * FROM credit.execute_drawdown_v013(oid);
END $$;
REVOKE ALL ON FUNCTION credit.execute_drawdown(uuid) FROM PUBLIC;GRANT EXECUTE ON FUNCTION credit.execute_drawdown(uuid) TO fink_credit_app;

CREATE OR REPLACE FUNCTION credit.pay_finance(actor uuid,cid uuid,mode text,requested_amount numeric,k text)
RETURNS SETOF credit.finance_payment LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,credit,pg_temp AS $$
DECLARE result credit.finance_payment%ROWTYPE;c credit.loan_contract%ROWTYPE;p credit.contract_payout%ROWTYPE;a credit.customer_account%ROWTYPE;
 total_n numeric;total_o numeric;cash numeric;budget numeric;borrow_n numeric:=0;left_n numeric;left_o numeric;take_n numeric;take_o numeric;
 op credit.drawdown_operation%ROWTYPE;inv record;income_n uuid;income_o uuid;principal_n numeric:=0;t timestamptz;
BEGIN
 IF current_setting('transaction_isolation')<>'read committed' THEN RAISE EXCEPTION 'CREDIT_TRANSACTION_REQUIRED';END IF;
 INSERT INTO credit.finance_payment(member_id,contract_id,kind,request_key,requested,status) VALUES(actor,cid,mode,k,requested_amount,'PROCESSING')
 ON CONFLICT(member_id,kind,request_key) DO NOTHING;
 SELECT * INTO result FROM credit.finance_payment WHERE member_id=actor AND kind=mode AND request_key=k FOR UPDATE;
 IF result.contract_id<>cid OR result.requested<>requested_amount THEN RAISE EXCEPTION 'CREDIT_IDEMPOTENCY_CONFLICT';END IF;
 SELECT * INTO c FROM credit.loan_contract WHERE contract_id=cid FOR UPDATE;
 IF c.member_id IS DISTINCT FROM actor THEN RAISE EXCEPTION 'CREDIT_CONTRACT_OWNER_MISMATCH';END IF;
 IF result.status IN('SUCCEEDED','NO_FUNDS') THEN RETURN NEXT result;RETURN;END IF;
 IF c.status<>'ACTIVE' THEN RAISE EXCEPTION 'CREDIT_CONTRACT_NOT_ACTIVE';END IF;
 PERFORM credit.require_finance_ready(cid);PERFORM credit.finance_funding_clear(cid);
 SELECT * INTO p FROM credit.contract_payout WHERE contract_id=cid FOR SHARE;
 SELECT * INTO a FROM credit.customer_account WHERE account_id=p.customer_account_id FOR UPDATE;
 IF a.member_id IS DISTINCT FROM actor OR a.status<>'ACTIVE' OR a.account_kind<>'CASH' OR a.currency<>'KRW' THEN RAISE EXCEPTION 'CREDIT_INVALID_PAYOUT_ACCOUNT';END IF;
 PERFORM ledger_account_id FROM credit.ledger_account WHERE ledger_account_id IN(c.principal_ledger_account_id,p.deposit_ledger_account_id) ORDER BY ledger_account_id FOR UPDATE;
 PERFORM invoice_id FROM credit.interest_invoice WHERE contract_id=cid ORDER BY invoice_id FOR UPDATE;
 SELECT coalesce(sum(normal_unpaid),0),coalesce(sum(overdue_unpaid),0) INTO total_n,total_o FROM credit.invoice_balance WHERE contract_id=cid
 AND(mode<>'AUTO' OR(collection_authorized AND effective_due<=(clock_timestamp() AT TIME ZONE 'Asia/Seoul')::date));
 IF mode='PRINCIPAL' AND total_n+total_o>0 THEN RAISE EXCEPTION 'CREDIT_PRIORITY_DEBT_PRESENT';END IF;
 IF mode<>'AUTO' AND requested_amount>c.used_principal+total_n+total_o THEN RAISE EXCEPTION 'CREDIT_EXCEEDS_TOTAL_DEBT';END IF;
 SELECT coalesce(sum(l.credit-l.debit),0) INTO cash FROM credit.journal_line l JOIN credit.journal j USING(journal_id) WHERE l.ledger_account_id=p.deposit_ledger_account_id AND j.status='POSTED';
 IF cash<0 THEN RAISE EXCEPTION 'CREDIT_LEDGER_INTEGRITY_FAILURE';END IF;
 IF mode='AUTO' AND cash<total_n+total_o AND coalesce((SELECT enabled FROM credit.interest_credit_consent WHERE contract_id=cid ORDER BY recorded_at DESC,consent_id DESC LIMIT 1),false) THEN
  -- Restricted/unknown/exhausted eligibility skips only borrowing; available cash remains usable.
  BEGIN
   borrow_n:=least(total_n+total_o-cash,c.agreed_limit-c.used_principal);
   IF borrow_n>0 THEN
    SELECT * INTO op FROM credit.reserve_drawdown(actor,cid,borrow_n,'sys.pay.'||result.payment_id::text||':borrow');
    SELECT * INTO op FROM credit.execute_drawdown(op.operation_id);cash:=cash+borrow_n;
    UPDATE credit.finance_payment SET borrow_operation=op.operation_id,borrowed=borrow_n WHERE payment_id=result.payment_id;
   END IF;
  EXCEPTION WHEN raise_exception THEN
   IF SQLERRM IN('CREDIT_ELIGIBILITY_RESTRICTED','CREDIT_ELIGIBILITY_UNKNOWN','CREDIT_ELIGIBILITY_EXPIRED','CREDIT_OUTSIDE_CONTRACT_TERM','CREDIT_DELINQUENT','CREDIT_CLOSING','CREDIT_BILLING_REVIEW_REQUIRED') THEN borrow_n:=0;
   ELSE RAISE;END IF;
  END;
 END IF;
 IF mode='AUTO' THEN budget:=least(cash,total_n+total_o);ELSE budget:=requested_amount;IF budget>cash THEN RAISE EXCEPTION 'CREDIT_INSUFFICIENT_CASH';END IF;END IF;
 left_o:=least(budget,total_o);left_n:=least(budget-left_o,total_n);principal_n:=CASE WHEN mode='AUTO' THEN 0 ELSE budget-left_o-left_n END;
 UPDATE credit.finance_payment SET overdue_paid=left_o,normal_paid=left_n,principal_paid=principal_n WHERE payment_id=result.payment_id;
 FOR inv IN SELECT * FROM credit.invoice_balance WHERE contract_id=cid AND(mode<>'AUTO' OR(collection_authorized AND effective_due<=(clock_timestamp() AT TIME ZONE 'Asia/Seoul')::date)) ORDER BY effective_due,invoice_id LOOP
  take_o:=least(left_o,inv.overdue_unpaid);take_n:=least(left_n,inv.normal_unpaid);
  IF take_o+take_n>0 THEN INSERT INTO credit.invoice_allocation VALUES(result.payment_id,inv.invoice_id,take_n,take_o);END IF;
  left_o:=left_o-take_o;left_n:=left_n-take_n;
 END LOOP;
 SELECT * INTO result FROM credit.finance_payment WHERE payment_id=result.payment_id;
 IF result.normal_paid+result.overdue_paid>0 THEN
  SELECT ledger_account_id INTO income_n FROM credit.ledger_account WHERE code='CREDIT_NORMAL_INTEREST' AND account_class='REVENUE' AND normal_side='CREDIT';
  SELECT ledger_account_id INTO income_o FROM credit.ledger_account WHERE code='CREDIT_OVERDUE_INTEREST' AND account_class='REVENUE' AND normal_side='CREDIT';
  t:=clock_timestamp();UPDATE credit.finance_payment SET journal_id=gen_random_uuid() WHERE payment_id=result.payment_id RETURNING * INTO result;
  INSERT INTO credit.journal(journal_id,operation_id,operation_leg,event_type,business_date,occurred_at) VALUES(result.journal_id,result.payment_id,'INTEREST_PAYMENT','CREDIT_INTEREST_PAYMENT',(t AT TIME ZONE 'Asia/Seoul')::date,t);
  INSERT INTO credit.journal_line VALUES(result.journal_id,1,p.deposit_ledger_account_id,result.normal_paid+result.overdue_paid,0);
  IF result.normal_paid>0 THEN INSERT INTO credit.journal_line VALUES(result.journal_id,2,income_n,0,result.normal_paid);END IF;
  IF result.overdue_paid>0 THEN INSERT INTO credit.journal_line VALUES(result.journal_id,3,income_o,0,result.overdue_paid);END IF;
  UPDATE credit.journal SET status='POSTED',posted_at=t WHERE journal_id=result.journal_id;
 END IF;
 IF principal_n>0 THEN
  SELECT * INTO op FROM credit.reserve_repayment(actor,cid,principal_n,'sys.pay.'||result.payment_id::text||':principal');
  SELECT * INTO op FROM credit.execute_repayment(op.operation_id);
  UPDATE credit.finance_payment SET principal_operation=op.operation_id WHERE payment_id=result.payment_id;
 END IF;
 SELECT * INTO c FROM credit.loan_contract WHERE contract_id=cid;
 SELECT coalesce(sum(l.credit-l.debit),0) INTO cash FROM credit.journal_line l JOIN credit.journal j USING(journal_id) WHERE l.ledger_account_id=p.deposit_ledger_account_id AND j.status='POSTED';
 UPDATE credit.finance_payment SET status=CASE WHEN budget=0 THEN 'NO_FUNDS' ELSE 'SUCCEEDED' END,principal_after=c.used_principal,available_after=c.agreed_limit-c.used_principal,cash_after=cash,executed_at=clock_timestamp() WHERE payment_id=result.payment_id RETURNING * INTO result;
 RETURN NEXT result;
END $$;
