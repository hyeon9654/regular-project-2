"""Pending integration suite: run only after approved V017 migration. No team DB or Redis."""
from concurrent.futures import ThreadPoolExecutor
from uuid import uuid4
import pytest
import psycopg
from pg_runtime import connection

def subject():return uuid4().int % (2**62) + 1

def test_identity_relogin_namespace_and_permissions():
    with connection() as c:
        s=subject()
        first=c.execute("SELECT credit.resolve_fink_identity('CUSTOMER',%s)",(s,)).fetchone()[0]
        assert first==c.execute("SELECT credit.resolve_fink_identity('CUSTOMER',%s)",(s,)).fetchone()[0]
        assert first!=c.execute("SELECT credit.resolve_fink_identity('STAFF',%s)",(s,)).fetchone()[0]
        with pytest.raises(psycopg.errors.InsufficientPrivilege):
            with c.transaction():c.execute('UPDATE credit.fink_identity SET subject=subject')
        with pytest.raises(psycopg.errors.RaiseException):
            with c.transaction():c.execute("SELECT credit.resolve_fink_identity('ADMIN',%s)",(s,))

def test_concurrent_first_mapping_is_unique():
    s=subject()
    def resolve(_):
        with connection() as c:
            return c.execute("SELECT credit.resolve_fink_identity('CUSTOMER',%s)",(s,)).fetchone()[0]
    with ThreadPoolExecutor(max_workers=4) as pool:ids=list(pool.map(resolve,range(4)))
    assert len(set(ids))==1
    # Committed mapping rows are UUID-isolated and deliberately preserved, no existing data cleanup.
