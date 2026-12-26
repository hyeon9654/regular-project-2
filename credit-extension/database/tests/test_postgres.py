"""Real tests against only fink_credit_dev on the approved 15432 cluster.

No fixtures from existing systems and no demo_minimal.sql are used. A few
committed synthetic journals remain as evidence for concurrency tests.
"""
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
import os
import subprocess
import threading
import time
from uuid import uuid4

import psycopg
from psycopg import sql
import pytest

from pg_runtime import connection, credentials, ROOT


@pytest.fixture
def db():
    conn = connection()
    try:
        yield conn
    finally:
        conn.rollback()
        conn.close()


def accounts(conn):
    ids = (uuid4(), uuid4())
    for value, kind, side in [(ids[0], "ASSET", "DEBIT"), (ids[1], "LIABILITY", "CREDIT")]:
        conn.execute("INSERT INTO credit.ledger_account(ledger_account_id,code,account_class,normal_side) VALUES(%s,%s,%s,%s)",
                     (value, "TEST-" + str(value), kind, side))
    return ids


def journal(conn, *, amounts=(100, 100), operation_id=None, posted=False):
    debit_account, credit_account = accounts(conn)
    identity = uuid4()
    conn.execute("INSERT INTO credit.journal(journal_id,operation_id,operation_leg,event_type,business_date,occurred_at) VALUES(%s,%s,'TEST','SCHEMA_TEST',CURRENT_DATE,CURRENT_TIMESTAMP)",
                 (identity, operation_id or uuid4()))
    for number, amount in enumerate(amounts, 1):
        conn.execute("INSERT INTO credit.journal_line(journal_id,line_no,ledger_account_id,debit,credit) VALUES(%s,%s,%s,%s,%s)",
                     (identity, number, debit_account if number == 1 else credit_account,
                      amount if number == 1 else 0, 0 if number == 1 else amount))
    if posted:
        conn.execute("UPDATE credit.journal SET status='POSTED',posted_at=CURRENT_TIMESTAMP WHERE journal_id=%s", (identity,))
    return identity, debit_account, credit_account


def rejected(conn, statement, params=(), code="23514"):
    with pytest.raises(psycopg.Error) as error:
        with conn.transaction():
            conn.execute(statement, params)
    assert error.value.sqlstate == code


def test_server_identity_and_flyway_history(db):
    row = db.execute("SELECT current_database(),current_user,host(inet_server_addr()),inet_server_port()").fetchone()
    assert row == ("fink_credit_dev", "fink_credit_app", "127.0.0.1", 15432)
    with connection("credit_owner") as admin:
        rows = admin.execute("SELECT version,success FROM credit.flyway_schema_history WHERE version IS NOT NULL ORDER BY installed_rank").fetchall()
    versions = [p.name.split("__", 1)[0][1:] for p in sorted((ROOT / "database/migrations").glob("V*__*.sql"))]
    assert rows == [(version, True) for version in versions]


def test_member_pk_unique_not_null_check(db):
    member = uuid4()
    db.execute("INSERT INTO credit.test_member(member_id,external_member_ref,display_name) VALUES(%s,'TEST-REFERENCE','TEST')", (member,))
    rejected(db, "INSERT INTO credit.test_member(member_id,display_name) VALUES(%s,'TEST')", (member,), "23505")
    rejected(db, "INSERT INTO credit.test_member(member_id,display_name) VALUES(%s,NULL)", (uuid4(),), "23502")
    rejected(db, "INSERT INTO credit.test_member(member_id,display_name,is_test) VALUES(%s,'TEST',false)", (uuid4(),))
    rejected(db, "INSERT INTO credit.test_member(member_id,external_member_ref,display_name) VALUES(%s,'TEST-REFERENCE','TEST')", (uuid4(),), "23505")


def test_customer_account_fk_unique_and_checks(db):
    member = uuid4()
    db.execute("INSERT INTO credit.test_member(member_id,display_name) VALUES(%s,'TEST')", (member,))
    number = "CRTEST-" + uuid4().hex
    db.execute("INSERT INTO credit.customer_account(account_id,member_id,account_no,account_kind) VALUES(%s,%s,%s,'CASH')", (uuid4(), member, number))
    rejected(db, "INSERT INTO credit.customer_account(account_id,member_id,account_no,account_kind) VALUES(%s,%s,%s,'CASH')", (uuid4(), member, number), "23505")
    rejected(db, "INSERT INTO credit.customer_account(account_id,member_id,account_no,account_kind) VALUES(%s,%s,%s,'CASH')", (uuid4(), uuid4(), "CRTEST-" + uuid4().hex), "23503")
    rejected(db, "INSERT INTO credit.customer_account(account_id,member_id,account_no,account_kind) VALUES(%s,%s,'OLD-ACCOUNT','CASH')", (uuid4(), member))
    rejected(db, "INSERT INTO credit.customer_account(account_id,member_id,account_no,account_kind,currency) VALUES(%s,%s,%s,'CASH','USD')", (uuid4(), member, "CRTEST-" + uuid4().hex))


@pytest.mark.parametrize("debit,credit", [(0, 0), (-1, 0), (1, 1)])
def test_line_amount_check(db, debit, credit):
    identity, account, _ = journal(db)
    rejected(db, "INSERT INTO credit.journal_line VALUES(%s,3,%s,%s,%s)", (identity, account, debit, credit))


def test_line_pk_fk_and_operation_unique(db):
    operation = uuid4()
    identity, account, _ = journal(db, operation_id=operation)
    rejected(db, "INSERT INTO credit.journal_line VALUES(%s,1,%s,1,0)", (identity, account), "23505")
    rejected(db, "INSERT INTO credit.journal_line VALUES(%s,3,%s,1,0)", (identity, uuid4()), "23503")
    rejected(db, "INSERT INTO credit.journal(journal_id,operation_id,operation_leg,event_type,business_date,occurred_at) VALUES(%s,%s,'TEST','SCHEMA_TEST',CURRENT_DATE,CURRENT_TIMESTAMP)", (uuid4(), operation), "23505")


def test_balanced_journal_commit():
    with connection() as conn:
        identity, _, _ = journal(conn, posted=True)
    with connection() as conn:
        assert conn.execute("SELECT status FROM credit.journal WHERE journal_id=%s", (identity,)).fetchone() == ("POSTED",)


@pytest.mark.parametrize("amounts", [(), (100,), (100, 99)])
def test_unbalanced_posting_rejected_at_commit(amounts):
    conn = connection()
    identity = None
    try:
        identity, _, _ = journal(conn, amounts=amounts, posted=True)
        with pytest.raises(psycopg.Error) as error:
            conn.commit()
        assert error.value.sqlstate == "P0001"
    finally:
        conn.rollback()
        conn.close()
    with connection() as conn:
        assert conn.execute("SELECT count(*) FROM credit.journal WHERE journal_id=%s", (identity,)).fetchone()[0] == 0


@pytest.mark.parametrize("action", ["header_update", "header_delete", "line_update", "line_delete", "line_insert"])
def test_posted_records_immutable_even_for_table_owner(action):
    with connection() as conn:
        identity, account, _ = journal(conn, posted=True)
    with connection("fink_credit_migrator") as conn:
        commands = {
            "header_update": ("UPDATE credit.journal SET event_type='CHANGED' WHERE journal_id=%s", (identity,)),
            "header_delete": ("DELETE FROM credit.journal WHERE journal_id=%s", (identity,)),
            "line_update": ("UPDATE credit.journal_line SET debit=200 WHERE journal_id=%s AND line_no=1", (identity,)),
            "line_delete": ("DELETE FROM credit.journal_line WHERE journal_id=%s", (identity,)),
            "line_insert": ("INSERT INTO credit.journal_line VALUES(%s,3,%s,1,0)", (identity, account)),
        }
        statement, params = commands[action]
        rejected(conn, statement, params, "P0001")


@pytest.mark.parametrize("statement", [
    "CREATE TABLE credit.forbidden_table(id integer)",
    "CREATE TABLE public.forbidden_table(id integer)",
    "CREATE TEMP TABLE forbidden_table(id integer)",
    "ALTER TABLE credit.journal DISABLE TRIGGER ALL",
    "DROP TRIGGER tr_journal_immutable ON credit.journal",
    "SET session_replication_role=replica",
    "TRUNCATE credit.journal",
    "UPDATE credit_guard.environment_marker SET project_code=project_code",
    "UPDATE credit.flyway_schema_history SET description=description",
    "SET ROLE fink_credit_migrator",
    "ALTER ROLE fink_credit_app SUPERUSER",
])
def test_app_cannot_bypass_constraints_or_modify_ddl(db, statement):
    rejected(db, statement, code="42501")


def test_defer_constraints_does_not_bypass_commit_check():
    conn = connection()
    try:
        conn.execute("SET CONSTRAINTS ALL DEFERRED")
        journal(conn, amounts=(10, 9), posted=True)
        with pytest.raises(psycopg.Error) as error:
            conn.commit()
        assert error.value.sqlstate == "P0001"
    finally:
        conn.rollback(); conn.close()


def test_transaction_error_rolls_back_every_record():
    identity = None
    with connection(autocommit=True) as conn:
        with pytest.raises(psycopg.Error):
            with conn.transaction():
                identity, _, _ = journal(conn)
                conn.execute("INSERT INTO credit.journal_line VALUES(%s,3,%s,1,0)", (identity, uuid4()))
        assert conn.execute("SELECT count(*) FROM credit.journal WHERE journal_id=%s", (identity,)).fetchone()[0] == 0


def wait_for_lock(pid):
    deadline = time.monotonic() + 5
    with connection("credit_owner", autocommit=True) as admin:
        while time.monotonic() < deadline:
            row = admin.execute("SELECT wait_event_type FROM pg_stat_activity WHERE pid=%s", (pid,)).fetchone()
            if row and row[0] == "Lock":
                return
            time.sleep(0.02)
    raise AssertionError("Expected competing credit transaction to wait for a row lock")


def competing_write(statement, params, started, state):
    with connection() as conn:
        state["pid"] = conn.execute("SELECT pg_backend_pid()").fetchone()[0]
        conn.execute("SET LOCAL lock_timeout='5s'")
        started.set()
        try:
            conn.execute(statement, params)
            conn.commit()
            return "COMMITTED"
        except psycopg.Error as error:
            conn.rollback()
            return error.sqlstate


def test_posting_wins_and_competing_line_insert_is_rejected():
    with connection() as setup:
        identity, account, _ = journal(setup)
    with connection() as posting, ThreadPoolExecutor(max_workers=1) as pool:
        posting.execute("UPDATE credit.journal SET status='POSTED',posted_at=CURRENT_TIMESTAMP WHERE journal_id=%s", (identity,))
        started, state = threading.Event(), {}
        future = pool.submit(competing_write, "INSERT INTO credit.journal_line VALUES(%s,3,%s,10,0)", (identity, account), started, state)
        assert started.wait(3)
        wait_for_lock(state["pid"])
        posting.commit()
        assert future.result(timeout=6) == "P0001"
    with connection() as conn:
        assert conn.execute("SELECT count(*) FROM credit.journal_line WHERE journal_id=%s", (identity,)).fetchone()[0] == 2


def test_line_insert_wins_and_competing_unbalanced_post_is_rejected():
    with connection() as setup:
        identity, account, _ = journal(setup)
    with connection() as editing, ThreadPoolExecutor(max_workers=1) as pool:
        editing.execute("INSERT INTO credit.journal_line VALUES(%s,3,%s,10,0)", (identity, account))
        started, state = threading.Event(), {}
        future = pool.submit(competing_write, "UPDATE credit.journal SET status='POSTED',posted_at=CURRENT_TIMESTAMP WHERE journal_id=%s", (identity,), started, state)
        assert started.wait(3)
        wait_for_lock(state["pid"])
        editing.commit()
        assert future.result(timeout=6) == "P0001"
    with connection() as conn:
        assert conn.execute("SELECT status FROM credit.journal WHERE journal_id=%s", (identity,)).fetchone()[0] == "DRAFT"


def test_repeatable_read_stale_snapshot_cannot_confirm_changed_lines():
    with connection() as setup:
        identity, account, _ = journal(setup)
    with connection() as stale:
        stale.execute("SET TRANSACTION ISOLATION LEVEL REPEATABLE READ")
        stale.execute("SELECT status FROM credit.journal WHERE journal_id=%s", (identity,)).fetchone()
        with connection() as editing:
            editing.execute("INSERT INTO credit.journal_line VALUES(%s,3,%s,10,0)", (identity, account))
        with pytest.raises(psycopg.errors.SerializationFailure):
            stale.execute("UPDATE credit.journal SET status='POSTED',posted_at=CURRENT_TIMESTAMP WHERE journal_id=%s", (identity,))
            stale.commit()
        stale.rollback()


def test_wrong_target_flyway_is_rejected_before_connection():
    values = credentials()
    env = dict(os.environ, CREDIT_DB_URL="jdbc:postgresql://127.0.0.1:15432/postgres",
               CREDIT_MIGRATIONS_ENABLED="true", CREDIT_MIGRATION_APPROVAL="CREDIT_DEV_MIGRATION_APPROVED",
               CREDIT_MIGRATION_PASSWORD=values["fink_credit_migrator"], CREDIT_INFRASTRUCTURE_ENABLED="false")
    result = subprocess.run(["C:/Program Files/Eclipse Adoptium/jdk-17.0.20.101-hotspot/bin/java.exe", "-jar",
                             str(ROOT / "credit-api/build/libs/credit-api-0.0.1-SNAPSHOT.jar"),
                             "--spring.main.web-application-type=none"], env=env, capture_output=True, timeout=30,
                            creationflags=subprocess.CREATE_NO_WINDOW)
    assert result.returncode != 0
    assert b"CREDIT_DATABASE_TARGET_REJECTED" in result.stdout + result.stderr
