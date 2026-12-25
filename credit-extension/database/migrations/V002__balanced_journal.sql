-- DRAFT: no loan execution / repayment / interest business implementation.
CREATE TABLE credit.journal (
    journal_id uuid PRIMARY KEY,
    operation_id uuid NOT NULL,
    operation_leg varchar(30) NOT NULL,
    event_type varchar(40) NOT NULL,
    status varchar(10) NOT NULL DEFAULT 'DRAFT' CHECK (status IN ('DRAFT','POSTED')),
    revision bigint NOT NULL DEFAULT 0 CHECK (revision >= 0),
    currency char(3) NOT NULL DEFAULT 'KRW' CHECK (currency='KRW'),
    business_date date NOT NULL,
    occurred_at timestamptz NOT NULL,
    posted_at timestamptz,
    reversal_of uuid REFERENCES credit.journal(journal_id),
    UNIQUE (operation_id, operation_leg),
    CHECK ((status='POSTED') = (posted_at IS NOT NULL)),
    CHECK (reversal_of IS NULL OR reversal_of <> journal_id)
);
CREATE INDEX ix_journal_business_date ON credit.journal(business_date, journal_id);

CREATE TABLE credit.journal_line (
    journal_id uuid NOT NULL REFERENCES credit.journal(journal_id),
    line_no integer NOT NULL CHECK (line_no > 0),
    ledger_account_id uuid NOT NULL REFERENCES credit.ledger_account(ledger_account_id),
    debit numeric(20,0) NOT NULL DEFAULT 0 CHECK (debit >= 0),
    credit numeric(20,0) NOT NULL DEFAULT 0 CHECK (credit >= 0),
    PRIMARY KEY (journal_id, line_no),
    CHECK ((debit > 0 AND credit = 0) OR (credit > 0 AND debit = 0))
);
CREATE INDEX ix_journal_line_account ON credit.journal_line(ledger_account_id, journal_id);

-- Row CHECK cannot validate an aggregate over multiple journal lines.
-- A deferred constraint validates the final transaction state, not insert order.
CREATE FUNCTION credit.check_posted_balance() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
    target_id uuid;
    header credit.journal%ROWTYPE;
    line_count bigint;
    debit_sum numeric;
    credit_sum numeric;
BEGIN
    IF TG_TABLE_NAME = 'journal' THEN
        target_id := NEW.journal_id;
    ELSE
        target_id := COALESCE(NEW.journal_id, OLD.journal_id);
    END IF;
    SELECT * INTO header FROM credit.journal WHERE journal_id=target_id;
    IF header.status = 'POSTED' THEN
        SELECT count(*), COALESCE(sum(debit),0), COALESCE(sum(credit),0)
          INTO line_count, debit_sum, credit_sum FROM credit.journal_line WHERE journal_id=target_id;
        IF line_count < 2 OR debit_sum <= 0 OR debit_sum <> credit_sum THEN
            RAISE EXCEPTION 'CREDIT_UNBALANCED_JOURNAL';
        END IF;
        IF EXISTS (SELECT 1 FROM credit.journal_line l JOIN credit.ledger_account a USING(ledger_account_id)
                   WHERE l.journal_id=target_id AND a.currency <> header.currency) THEN
            RAISE EXCEPTION 'CREDIT_CURRENCY_MISMATCH';
        END IF;
    END IF;
    RETURN NULL;
END $$;

CREATE CONSTRAINT TRIGGER ct_journal_balance
AFTER INSERT OR UPDATE ON credit.journal DEFERRABLE INITIALLY DEFERRED
FOR EACH ROW EXECUTE FUNCTION credit.check_posted_balance();
CREATE CONSTRAINT TRIGGER ct_journal_line_balance
AFTER INSERT OR UPDATE OR DELETE ON credit.journal_line DEFERRABLE INITIALLY DEFERRED
FOR EACH ROW EXECUTE FUNCTION credit.check_posted_balance();

CREATE FUNCTION credit.protect_posted_journal() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE target_id uuid;
        parent_status varchar(10);
BEGIN
    IF TG_TABLE_NAME = 'journal' THEN
        IF OLD.status='POSTED' THEN RAISE EXCEPTION 'CREDIT_POSTED_JOURNAL_IMMUTABLE'; END IF;
    ELSE
        IF TG_OP='UPDATE' AND NEW.journal_id <> OLD.journal_id THEN
            RAISE EXCEPTION 'CREDIT_LINE_JOURNAL_IMMUTABLE';
        END IF;
        IF TG_OP='DELETE' THEN target_id := OLD.journal_id; ELSE target_id := NEW.journal_id; END IF;
        -- Serialize draft-line edits and posting on the same parent row.
        SELECT status INTO parent_status FROM credit.journal WHERE journal_id=target_id FOR UPDATE;
        IF parent_status='POSTED' THEN
            RAISE EXCEPTION 'CREDIT_POSTED_JOURNAL_IMMUTABLE';
        END IF;
        -- A real parent write also detects stale snapshots at REPEATABLE READ.
        UPDATE credit.journal SET revision=revision+1 WHERE journal_id=target_id;
    END IF;
    IF TG_OP='DELETE' THEN RETURN OLD; ELSE RETURN NEW; END IF;
END $$;
CREATE TRIGGER tr_journal_immutable BEFORE UPDATE OR DELETE ON credit.journal
FOR EACH ROW EXECUTE FUNCTION credit.protect_posted_journal();
CREATE TRIGGER tr_journal_line_immutable BEFORE INSERT OR UPDATE OR DELETE ON credit.journal_line
FOR EACH ROW EXECUTE FUNCTION credit.protect_posted_journal();
