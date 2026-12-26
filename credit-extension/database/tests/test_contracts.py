"""Contract foundation tests: approved independent PostgreSQL only, never real customers."""
from concurrent.futures import ThreadPoolExecutor
from datetime import date, datetime, timezone
from decimal import Decimal
import threading
from uuid import uuid4

import psycopg
import pytest

from pg_runtime import connection
from test_postgres import rejected, wait_for_lock, journal


def prerequisites(conn, member=None):
    member = member or uuid4()
    conn.execute("INSERT INTO credit.test_member(member_id,display_name) VALUES(%s,%s) ON CONFLICT DO NOTHING",
                 (member, "PHASE03_TEST_" + uuid4().hex))
    account = uuid4()
    conn.execute("INSERT INTO credit.ledger_account(ledger_account_id,code,account_class,normal_side) VALUES(%s,%s,'ASSET','DEBIT')",
                 (account, "PHASE03-" + account.hex))
    return member, account


def insert_contract(conn, *, member=None, account=None, **overrides):
    if account is None:
        member, account = prerequisites(conn, member)
    now = datetime.now(timezone.utc)
    values = dict(contract_id=uuid4(), member_id=member, principal_ledger_account_id=account,
                  agreed_limit=500000, used_principal=0, status="ACTIVE", start_date=date(2024,2,29),
                  maturity_date=date(2025,2,28), annual_rate=Decimal("0.05"), payment_day=15,
                  created_at=now, updated_at=now, version=0)
    values.update(overrides)
    from psycopg import sql
    conn.execute(sql.SQL("INSERT INTO credit.loan_contract ({}) VALUES ({})").format(
        sql.SQL(',').join(map(sql.Identifier,values)), sql.SQL(',').join(sql.Placeholder() for _ in values)), tuple(values.values()))
    return values


@pytest.fixture
def db():
    conn = connection()
    try:
        yield conn
    finally:
        conn.rollback()
        conn.close()


@pytest.mark.parametrize("limit,rate,day", [(500000,"0",1),(30000000,"0.12",28)])
def test_approved_contract_boundaries(db, limit, rate, day):
    c = insert_contract(db, agreed_limit=limit, annual_rate=Decimal(rate), payment_day=day)
    db.execute("SET CONSTRAINTS ALL IMMEDIATE")
    assert db.execute("SELECT agreed_limit-used_principal,status FROM credit.loan_contract WHERE contract_id=%s",
                      (c['contract_id'],)).fetchone() == (limit,"ACTIVE")


@pytest.mark.parametrize("field,value", [
    ("agreed_limit",499999),("agreed_limit",30000001),("agreed_limit",550000),
    ("agreed_limit",Decimal("500000.1")),("agreed_limit",Decimal("NaN")),
    ("used_principal",-1),("used_principal",500001),("used_principal",Decimal("0.1")),
    ("used_principal",Decimal("NaN")),("annual_rate",Decimal("-0.0001")),
    ("annual_rate",Decimal("0.120000000001")),("annual_rate",Decimal("12")),
    ("annual_rate",Decimal("0.0123456789012")),("annual_rate",Decimal("NaN")),
    ("payment_day",0),("payment_day",29),("status","DELINQUENT"),
    ("maturity_date",date(2024,2,29)),("maturity_date",date(2025,3,1)),
])
def test_database_rejects_financial_invariant_violation(db, field, value):
    with pytest.raises(psycopg.errors.CheckViolation):
        with db.transaction():
            insert_contract(db, **{field:value})


@pytest.mark.parametrize("field",["member_id","agreed_limit","used_principal","annual_rate","payment_day","status","created_at","updated_at"])
def test_database_required_contract_fields(db, field):
    with pytest.raises(psycopg.errors.NotNullViolation):
        with db.transaction():
            insert_contract(db, **{field:None})


def test_contract_pk_member_fk_and_dedicated_account_unique(db):
    c = insert_contract(db)
    with pytest.raises(psycopg.errors.UniqueViolation):
        with db.transaction():
            insert_contract(db, contract_id=c['contract_id'])
    with pytest.raises(psycopg.errors.ForeignKeyViolation):
        with db.transaction():
            _, account = prerequisites(db)
            insert_contract(db, member=uuid4(), account=account)
    with pytest.raises(psycopg.errors.UniqueViolation):
        with db.transaction():
            insert_contract(db, member=c['member_id'], account=c['principal_ledger_account_id'],status="CLOSED")


def test_zero_principal_keeps_active_and_member_unique(db):
    c = insert_contract(db)
    assert db.execute("SELECT status FROM credit.loan_contract WHERE contract_id=%s",(c['contract_id'],)).fetchone()==("ACTIVE",)
    with pytest.raises(psycopg.errors.UniqueViolation):
        with db.transaction():
            insert_contract(db, member=c['member_id'])


@pytest.mark.parametrize("start,end",[(date(2024,2,29),date(2025,2,28)),(date(2025,1,31),date(2026,1,31)),
                                      (date(2023,2,28),date(2024,2,28)),(date(2023,12,31),date(2024,12,31))])
def test_calendar_year_maturity_matches_java(db,start,end):
    insert_contract(db,start_date=start,maturity_date=end)
    db.execute("SET CONSTRAINTS ALL IMMEDIATE")


def test_valid_structural_transitions_version_and_terminal_state(db):
    c = insert_contract(db,status="AGREEMENT_PENDING")
    for status in ["ACTIVE","CLOSED"]:
        db.execute("UPDATE credit.loan_contract SET status=%s,version=version+1,updated_at=clock_timestamp() WHERE contract_id=%s",
                   (status,c['contract_id']))
    rejected(db,"UPDATE credit.loan_contract SET status='ACTIVE',version=version+1 WHERE contract_id=%s",(c['contract_id'],),"P0001")
    rejected(db,"UPDATE credit.loan_contract SET version=version+2 WHERE contract_id=%s",(c['contract_id'],),"P0001")
    assert db.execute("SELECT status,version FROM credit.loan_contract WHERE contract_id=%s",(c['contract_id'],)).fetchone()==("CLOSED",2)


def test_cannot_skip_agreement_or_change_immutable_terms(db):
    c = insert_contract(db,status="AGREEMENT_PENDING")
    rejected(db,"UPDATE credit.loan_contract SET status='CLOSED',version=version+1 WHERE contract_id=%s",(c['contract_id'],),"P0001")
    for assignment in ["agreed_limit=600000","annual_rate=0.06","payment_day=16","member_id=gen_random_uuid()"]:
        rejected(db,"UPDATE credit.loan_contract SET "+assignment+",version=version+1 WHERE contract_id=%s",(c['contract_id'],),"P0001")


def test_principal_changes_and_linked_postings_need_future_engine(db):
    c = insert_contract(db)
    rejected(db,"UPDATE credit.loan_contract SET used_principal=1,version=version+1 WHERE contract_id=%s",(c['contract_id'],),"P0001")
    identity,_,_=journal(db)
    rejected(db,"INSERT INTO credit.journal_line VALUES(%s,3,%s,1,0)",
             (identity,c['principal_ledger_account_id']),"P0001")
    rejected(db,"UPDATE credit.ledger_account SET code=code||'-CHANGED' WHERE ledger_account_id=%s",
             (c['principal_ledger_account_id'],),"P0001")


def test_contract_cannot_claim_unposted_principal(db):
    with pytest.raises(psycopg.Error) as error:
        with db.transaction():
            insert_contract(db,used_principal=1)
            db.execute("SET CONSTRAINTS ALL IMMEDIATE")
    assert error.value.sqlstate=="P0001"


def test_snapshot_can_represent_balanced_existing_test_principal(db):
    # Test-only setup posts before binding. There is no application funding method.
    identity,asset,_=journal(db,amounts=(123456,123456),posted=True)
    member,_=prerequisites(db)
    c=insert_contract(db,member=member,account=asset,used_principal=123456)
    db.execute("SET CONSTRAINTS ALL IMMEDIATE")
    assert db.execute("SELECT agreed_limit-used_principal FROM credit.loan_contract WHERE contract_id=%s",
                      (c['contract_id'],)).fetchone()==(376544,)
    rejected(db,"UPDATE credit.loan_contract SET status='CLOSED',version=version+1 WHERE contract_id=%s",(c['contract_id'],))


def test_app_cannot_bypass_contract_guards(db):
    c=insert_contract(db)
    for statement in ["ALTER TABLE credit.loan_contract DISABLE TRIGGER ALL","TRUNCATE credit.loan_contract",
                      "DROP TRIGGER tr_loan_contract_guard ON credit.loan_contract"]:
        rejected(db,statement,code="42501")
    rejected(db,"DELETE FROM credit.loan_contract WHERE contract_id=%s",(c['contract_id'],),"42501")


def test_contract_and_fixture_insert_are_fully_rolled_back():
    identity=uuid4()
    with connection() as conn:
        with pytest.raises(psycopg.errors.CheckViolation):
            with conn.transaction():
                insert_contract(conn,contract_id=identity)
                insert_contract(conn,agreed_limit=1)
        assert conn.execute("SELECT count(*) FROM credit.loan_contract WHERE contract_id=%s",(identity,)).fetchone()[0]==0


def test_concurrent_active_contract_insert_has_exactly_one_winner():
    with connection() as setup:
        member,account1=prerequisites(setup)
        _,account2=prerequisites(setup,member)
    # This one successful synthetic ACTIVE contract is retained; no existing data is deleted.
    state={}; started=threading.Event()
    def competitor():
        with connection() as conn:
            state['pid']=conn.execute("SELECT pg_backend_pid()").fetchone()[0]
            conn.execute("SET LOCAL lock_timeout='5s'")
            started.set()
            try:
                insert_contract(conn,member=member,account=account2)
                conn.commit()
                return "COMMITTED"
            except psycopg.Error as error:
                conn.rollback()
                return error.sqlstate
    with connection() as first,ThreadPoolExecutor(max_workers=1) as pool:
        insert_contract(first,member=member,account=account1)
        future=pool.submit(competitor)
        assert started.wait(3)
        wait_for_lock(state['pid'])
        first.commit()
        assert future.result(timeout=6)=="23505"
    with connection() as conn:
        assert conn.execute("SELECT count(*) FROM credit.loan_contract WHERE member_id=%s AND status='ACTIVE'",(member,)).fetchone()[0]==1


def test_concurrent_version_compare_and_swap_rejects_stale_writer():
    with connection() as setup:
        c=insert_contract(setup)
    state={}; started=threading.Event()
    statement="UPDATE credit.loan_contract SET status='CLOSED',version=version+1,updated_at=clock_timestamp() WHERE contract_id=%s AND version=0"
    def competitor():
        with connection() as conn:
            state['pid']=conn.execute("SELECT pg_backend_pid()").fetchone()[0]
            conn.execute("SET LOCAL lock_timeout='5s'")
            started.set()
            result=conn.execute(statement,(c['contract_id'],))
            conn.commit()
            return result.rowcount
    with connection() as first,ThreadPoolExecutor(max_workers=1) as pool:
        assert first.execute(statement,(c['contract_id'],)).rowcount==1
        future=pool.submit(competitor)
        assert started.wait(3)
        wait_for_lock(state['pid'])
        first.commit()
        assert future.result(timeout=6)==0
