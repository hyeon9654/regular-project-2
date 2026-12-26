-- APPROVAL REQUIRED. Manual fixture; not included in the application artifact or Flyway locations.
BEGIN;
DO $$ BEGIN
    IF current_database() <> 'fink_credit_dev' OR NOT EXISTS (
        SELECT 1 FROM credit_guard.environment_marker WHERE singleton AND project_code='credit-extension-dev-v1'
    ) THEN RAISE EXCEPTION 'CREDIT_DATABASE_IDENTITY_REJECTED'; END IF;
END $$;
INSERT INTO credit.test_member(member_id,display_name)
VALUES ('00000000-0000-0000-0000-000000000001','DEMO-001');
INSERT INTO credit.customer_account(account_id,member_id,account_no,account_kind)
VALUES ('10000000-0000-0000-0000-000000000001','00000000-0000-0000-0000-000000000001','CRTEST-0001','CASH');
INSERT INTO credit.ledger_account(ledger_account_id,customer_account_id,code,account_class,normal_side)
VALUES ('20000000-0000-0000-0000-000000000001',NULL,'TEST_SETTLEMENT_ASSET','ASSET','DEBIT'),
       ('20000000-0000-0000-0000-000000000002','10000000-0000-0000-0000-000000000001','DEMO_CASH_LIABILITY','LIABILITY','CREDIT');
INSERT INTO credit.journal(journal_id,operation_id,operation_leg,event_type,business_date,occurred_at)
VALUES ('30000000-0000-0000-0000-000000000001','40000000-0000-0000-0000-000000000001','OPENING','TEST_OPENING',
        DATE '2026-12-26',TIMESTAMPTZ '2026-12-26 09:00:00+09');
INSERT INTO credit.journal_line(journal_id,line_no,ledger_account_id,debit,credit)
VALUES ('30000000-0000-0000-0000-000000000001',1,'20000000-0000-0000-0000-000000000001',100000,0),
       ('30000000-0000-0000-0000-000000000001',2,'20000000-0000-0000-0000-000000000002',0,100000);
UPDATE credit.journal SET status='POSTED',posted_at=TIMESTAMPTZ '2026-12-26 09:00:00+09'
 WHERE journal_id='30000000-0000-0000-0000-000000000001';
COMMIT;
