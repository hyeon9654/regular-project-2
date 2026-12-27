"""Actual DB engine, privileges, failure injection and independent-connection races.

Positive observations and failure triggers live only in tests. Single-connection
cases use owner-created fixtures then SET LOCAL ROLE app and rollback everything.
Permission escalation tests use a real app login, not SET ROLE from an owner login.
"""
from concurrent.futures import ThreadPoolExecutor
from datetime import timedelta
from decimal import Decimal
from uuid import uuid4
import threading

import psycopg
from psycopg import sql
from psycopg.rows import dict_row
import pytest

from pg_runtime import connection
from test_postgres import wait_for_lock


def seed(conn, *, limit=1000000, state="ACTIVE", start=None, account_state="ACTIVE", member=None):
    data={k:uuid4() for k in ["member","contract","account","principal","deposit"]}
    if member is None:
        conn.execute("INSERT INTO credit.test_member(member_id,display_name) VALUES(%s,%s)",
                     (data['member'],'PHASE03_02_'+data['member'].hex))
    else:
        data['member']=member
    if start is None:
        start=conn.execute("SELECT (clock_timestamp() AT TIME ZONE 'Asia/Seoul')::date").fetchone()[0]
    conn.execute("INSERT INTO credit.customer_account(account_id,member_id,account_no,account_kind,status) VALUES(%s,%s,%s,'CASH',%s)",
                 (data['account'],data['member'],'CRTEST-'+data['account'].hex,account_state))
    conn.execute("INSERT INTO credit.ledger_account(ledger_account_id,code,account_class,normal_side) VALUES(%s,%s,'ASSET','DEBIT')",
                 (data['principal'],'DRAWDOWN-'+data['principal'].hex))
    conn.execute("INSERT INTO credit.ledger_account(ledger_account_id,code,customer_account_id,account_class,normal_side) VALUES(%s,%s,%s,'LIABILITY','CREDIT')",
                 (data['deposit'],'DRAWDOWN-'+data['deposit'].hex,data['account']))
    conn.execute("INSERT INTO credit.loan_contract(contract_id,member_id,principal_ledger_account_id,agreed_limit,status,start_date,maturity_date,annual_rate,payment_day,created_at,updated_at) "
                 "VALUES(%s,%s,%s,%s,%s,%s,(%s::date+interval '1 year')::date,0.05,15,clock_timestamp(),clock_timestamp())",
                 (data['contract'],data['member'],data['principal'],limit,state,start,start))
    conn.execute("INSERT INTO credit.contract_payout VALUES(%s,%s,%s)",(data['contract'],data['account'],data['deposit']))
    conn.execute("INSERT INTO credit.drawdown_eligibility VALUES(%s,'CLEAR','CLEAR','CLEAR','CLEAR',true,clock_timestamp(),'TEST_FIXTURE') "
                 "ON CONFLICT(member_id) DO UPDATE SET observed_at=clock_timestamp()",(data['member'],))
    return data


def call(conn,data,amount=1,key="key"):
    with conn.cursor(row_factory=dict_row) as cur:
        cur.execute("SELECT * FROM credit.reserve_drawdown(%s,%s,%s,%s)",(data['member'],data['contract'],amount,key))
        record=cur.fetchone()
        if record['status']=='SUCCEEDED':
            return record
        cur.execute('SELECT * FROM credit.execute_drawdown(%s)',(record['operation_id'],))
        return cur.fetchone()


def totals(conn,data):
    principal=conn.execute('SELECT used_principal FROM credit.loan_contract WHERE contract_id=%s',(data['contract'],)).fetchone()[0]
    cash=conn.execute("SELECT coalesce(sum(l.credit-l.debit),0) FROM credit.journal_line l JOIN credit.journal j USING(journal_id) "
                      "WHERE l.ledger_account_id=%s AND j.status='POSTED'",(data['deposit'],)).fetchone()[0]
    count=conn.execute('SELECT count(*) FROM credit.drawdown_operation WHERE contract_id=%s',(data['contract'],)).fetchone()[0]
    return principal,cash,count


@pytest.fixture
def case():
    conn=connection('credit_owner')
    data=seed(conn)
    conn.execute('SET LOCAL ROLE fink_credit_app')
    try:
        yield conn,data
    finally:
        conn.rollback();conn.close()


def rejection(conn,data,code,amount=1,key="reject"):
    before=totals(conn,data)
    with pytest.raises(psycopg.Error) as error:
        with conn.transaction():
            call(conn,data,amount,key)
    assert code in str(error.value)
    assert totals(conn,data)==before


def test_first_additional_one_won_and_entire_remaining_limit(case):
    conn,d=case
    for amount,key in [(1,'one'),(123456,'additional'),(876543,'remaining')]:
        result=call(conn,d,amount,key)
        assert result['amount']==amount
        assert result['available_after']==1000000-result['principal_after']
        assert conn.execute('SELECT sum(debit),sum(credit),count(*) FROM credit.journal_line WHERE journal_id=%s',
                            (result['journal_id'],)).fetchone()==(amount,amount,2)
    assert totals(conn,d)==(1000000,1000000,3)
    conn.execute('SET CONSTRAINTS ALL IMMEDIATE')
    conn.execute('SET CONSTRAINTS ALL DEFERRED')
    rejection(conn,d,'CREDIT_INSUFFICIENT_CREDIT_LIMIT',key='exhausted')


@pytest.mark.parametrize('amount',[0,-1,Decimal('0.1'),Decimal('NaN'),Decimal('Infinity'),1000001])
def test_invalid_or_excessive_amount(case,amount):
    conn,d=case
    rejection(conn,d,'CREDIT_INSUFFICIENT_CREDIT_LIMIT' if amount==1000001 else 'CREDIT_INVALID_DRAWDOWN_AMOUNT',amount)


@pytest.mark.parametrize('field,state',[(field,state) for field in ['fds','frozen','explanation','delinquency'] for state in ['RESTRICTED','UNKNOWN']])
def test_each_restriction_and_unknown_is_independent(case,field,state):
    conn,d=case
    conn.execute('RESET ROLE')
    conn.execute(sql.SQL('UPDATE credit.drawdown_eligibility SET {}=%s WHERE member_id=%s').format(sql.Identifier(field)),(state,d['member']))
    conn.execute('SET LOCAL ROLE fink_credit_app')
    rejection(conn,d,'CREDIT_ELIGIBILITY_RESTRICTED' if state=='RESTRICTED' else 'CREDIT_ELIGIBILITY_UNKNOWN')


@pytest.mark.parametrize('change,code',[
    ("confirmed=false",'CREDIT_ELIGIBILITY_UNKNOWN'),
    ("observed_at=clock_timestamp()+interval '10 seconds'",'CREDIT_ELIGIBILITY_UNKNOWN'),
    ("observed_at=clock_timestamp()-interval '60 seconds'",'CREDIT_ELIGIBILITY_EXPIRED')])
def test_missing_confirmation_future_or_sixty_second_old_observation(case,change,code):
    conn,d=case;conn.execute('RESET ROLE')
    conn.execute('UPDATE credit.drawdown_eligibility SET '+change+' WHERE member_id=%s',(d['member'],))
    conn.execute('SET LOCAL ROLE fink_credit_app');rejection(conn,d,code)


def test_missing_provider_fails_closed(case):
    conn,d=case;conn.execute('RESET ROLE')
    conn.execute('DELETE FROM credit.drawdown_eligibility WHERE member_id=%s',(d['member'],))
    conn.execute('SET LOCAL ROLE fink_credit_app');rejection(conn,d,'CREDIT_ELIGIBILITY_UNKNOWN')


@pytest.mark.parametrize('state',['AGREEMENT_PENDING','CLOSED'])
def test_inactive_contracts(state):
    with connection('credit_owner') as conn:
        d=seed(conn,state=state);conn.execute('SET LOCAL ROLE fink_credit_app')
        rejection(conn,d,'CREDIT_CONTRACT_NOT_ACTIVE');conn.rollback()


@pytest.mark.parametrize('mode',['before_start','maturity_day'])
def test_term_boundaries(mode):
    with connection('credit_owner') as conn:
        today=conn.execute("SELECT (clock_timestamp() AT TIME ZONE 'Asia/Seoul')::date").fetchone()[0]
        start=today+timedelta(days=1) if mode=='before_start' else today.replace(year=today.year-1)
        d=seed(conn,start=start);conn.execute('SET LOCAL ROLE fink_credit_app')
        rejection(conn,d,'CREDIT_OUTSIDE_CONTRACT_TERM');conn.rollback()


@pytest.mark.parametrize('state',['FROZEN','CLOSED'])
def test_payout_account_restrictions(state):
    with connection('credit_owner') as conn:
        d=seed(conn,account_state=state);conn.execute('SET LOCAL ROLE fink_credit_app')
        rejection(conn,d,'CREDIT_INVALID_PAYOUT_ACCOUNT');conn.rollback()


def test_foreign_contract_and_destination_binding_are_rejected(case):
    conn,d=case;conn.execute('RESET ROLE');other=seed(conn)
    for payout,ledger in [(other['account'],other['deposit']),(d['account'],d['principal']),(d['account'],other['deposit'])]:
      with pytest.raises(psycopg.Error) as error:
        with conn.transaction():
            # Create an unbound inactive contract, then try the other customer's cash destination.
            c=uuid4()
            conn.execute("INSERT INTO credit.ledger_account(ledger_account_id,code,account_class,normal_side) VALUES(%s,%s,'ASSET','DEBIT')",(c,'UNBOUND-'+c.hex))
            target=uuid4()
            conn.execute("INSERT INTO credit.loan_contract SELECT %s,member_id,%s,agreed_limit,0,'CLOSED',start_date,maturity_date,annual_rate,payment_day,created_at,updated_at,0 FROM credit.loan_contract WHERE contract_id=%s",
                         (target,c,d['contract']))
            conn.execute('INSERT INTO credit.contract_payout VALUES(%s,%s,%s)',(target,payout,ledger))
      assert 'CREDIT_INVALID_PAYOUT_ACCOUNT' in str(error.value)
    conn.execute('SET LOCAL ROLE fink_credit_app')
    fake=dict(d,member=other['member'])
    rejection(conn,fake,'CREDIT_CONTRACT_OWNER_MISMATCH')


def test_success_replay_ignores_new_restrictions_and_conflicts_on_changed_content(case):
    conn,d=case;first=call(conn,d,Decimal('1.000'),'replay')
    conn.execute('RESET ROLE')
    conn.execute("UPDATE credit.drawdown_eligibility SET fds='RESTRICTED',observed_at=clock_timestamp()-interval '1 day' WHERE member_id=%s",(d['member'],))
    conn.execute("UPDATE credit.customer_account SET status='FROZEN' WHERE account_id=%s",(d['account'],))
    other=seed(conn,state='CLOSED',member=d['member'])
    conn.execute('SET LOCAL ROLE fink_credit_app')
    assert call(conn,d,1,'replay')==first
    rejection(conn,d,'CREDIT_IDEMPOTENCY_CONFLICT',2,'replay')
    rejection(conn,other,'CREDIT_IDEMPOTENCY_CONFLICT',1,'replay')
    assert totals(conn,d)==(1,1,1)


def test_business_rejection_does_not_occupy_key_and_rechecks_current_state(case):
    conn,d=case;conn.execute('RESET ROLE')
    conn.execute("UPDATE credit.drawdown_eligibility SET explanation='RESTRICTED' WHERE member_id=%s",(d['member'],))
    conn.execute('SET LOCAL ROLE fink_credit_app');rejection(conn,d,'CREDIT_ELIGIBILITY_RESTRICTED',key='retry')
    conn.execute('RESET ROLE')
    conn.execute("UPDATE credit.drawdown_eligibility SET explanation='CLEAR',observed_at=clock_timestamp() WHERE member_id=%s",(d['member'],))
    conn.execute('SET LOCAL ROLE fink_credit_app')
    assert call(conn,d,1,'retry')['principal_after']==1


@pytest.mark.parametrize('table,event,condition',[
    ('journal','AFTER INSERT',"NEW.event_type='CREDIT_DRAWDOWN'"),
    ('journal_line','AFTER INSERT','NEW.line_no=2'),
    ('journal','AFTER UPDATE OF status',"NEW.status='POSTED'"),
    ('loan_contract','AFTER UPDATE OF used_principal','NEW.used_principal<>OLD.used_principal'),
    ('drawdown_operation','BEFORE UPDATE OF status',"NEW.status='SUCCEEDED'"),
    ('drawdown_operation','AFTER UPDATE OF status',"NEW.status='SUCCEEDED'")])
def test_every_financial_failure_point_rolls_back_and_same_key_can_retry(case,table,event,condition):
    conn,d=case;conn.execute('RESET ROLE')
    conn.execute("CREATE FUNCTION pg_temp.drawdown_failure() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN RAISE EXCEPTION 'TEST_ONLY_INJECTED_FAILURE'; END $$")
    conn.execute(sql.SQL('CREATE TRIGGER test_only_drawdown_failure {} ON credit.{} FOR EACH ROW WHEN ({}) EXECUTE FUNCTION pg_temp.drawdown_failure()').format(
        sql.SQL(event),sql.Identifier(table),sql.SQL(condition)))
    conn.execute('SET LOCAL ROLE fink_credit_app')
    rejection(conn,d,'TEST_ONLY_INJECTED_FAILURE',500,'failure-retry')
    conn.execute('RESET ROLE');conn.execute(sql.SQL('DROP TRIGGER test_only_drawdown_failure ON credit.{}').format(sql.Identifier(table)))
    conn.execute('SET LOCAL ROLE fink_credit_app')
    assert call(conn,d,500,'failure-retry')['principal_after']==500


def test_existing_inconsistent_principal_is_detected(case):
    conn,d=case;conn.execute('RESET ROLE')
    # Flush the valid fixture before test-only DDL; PostgreSQL rejects ALTER with pending events.
    conn.execute('SET CONSTRAINTS ALL IMMEDIATE')
    conn.execute('SET CONSTRAINTS ALL DEFERRED')
    conn.execute('ALTER TABLE credit.loan_contract DISABLE TRIGGER USER')
    conn.execute('UPDATE credit.loan_contract SET used_principal=1 WHERE contract_id=%s',(d['contract'],))
    conn.execute('ALTER TABLE credit.loan_contract ENABLE TRIGGER USER')
    conn.execute('SET LOCAL ROLE fink_credit_app')
    rejection(conn,d,'CREDIT_LEDGER_INTEGRITY_FAILURE')


def test_pending_request_cannot_commit_without_a_financial_result(case):
    conn,d=case
    with pytest.raises(psycopg.Error):
        with conn.transaction():
            conn.execute('SELECT * FROM credit.reserve_drawdown(%s,%s,1,%s)',(d['member'],d['contract'],'unfinished'))
            conn.execute('SET CONSTRAINTS ALL IMMEDIATE')
    assert totals(conn,d)==(0,0,0)


def test_real_app_login_cannot_forge_observations_results_or_permissions():
    with connection() as conn:
        for statement in [
            "INSERT INTO credit.drawdown_eligibility SELECT * FROM credit.drawdown_eligibility LIMIT 1",
            "UPDATE credit.drawdown_operation SET amount=amount+1",
            "INSERT INTO credit.contract_payout SELECT * FROM credit.contract_payout LIMIT 1",
            "ALTER TABLE credit.loan_contract DISABLE TRIGGER ALL",
            "SET session_replication_role=replica","SET ROLE fink_credit_migrator",
            "SELECT credit.validate_drawdown_result(gen_random_uuid())"]:
            with pytest.raises(psycopg.errors.InsufficientPrivilege):
                with conn.transaction():conn.execute(statement)
        assert conn.execute("SELECT count(*) FROM pg_proc p CROSS JOIN LATERAL "
            "aclexplode(coalesce(p.proacl,acldefault('f',p.proowner))) a "
            "WHERE p.oid='credit.execute_drawdown(uuid)'::regprocedure AND a.grantee=0 AND a.privilege_type='EXECUTE'").fetchone()==(0,)


def test_success_result_and_posted_journal_are_immutable(case):
    conn,d=case;r=call(conn,d,1,'immutable');conn.execute('SET LOCAL ROLE fink_credit_migrator')
    for statement,param in [
        ('UPDATE credit.drawdown_operation SET amount=amount+1 WHERE operation_id=%s',r['operation_id']),
        ('DELETE FROM credit.drawdown_operation WHERE operation_id=%s',r['operation_id']),
        ('UPDATE credit.journal SET event_type=event_type WHERE journal_id=%s',r['journal_id']),
        ('DELETE FROM credit.journal_line WHERE journal_id=%s',r['journal_id'])]:
        with pytest.raises(psycopg.Error):
            with conn.transaction():conn.execute(statement,(param,))


def test_raw_principal_and_drawdown_journal_ignore_spoofed_session_flags(case):
    conn,d=case
    conn.execute("SELECT set_config('credit.drawdown_engine','true',true)")
    with pytest.raises(psycopg.Error) as error:
        with conn.transaction():
            conn.execute('UPDATE credit.loan_contract SET used_principal=1,version=version+1 WHERE contract_id=%s',(d['contract'],))
    assert 'CREDIT_PRINCIPAL_ENGINE_NOT_IMPLEMENTED' in str(error.value)
    with pytest.raises(psycopg.Error) as error:
        with conn.transaction():
            conn.execute("INSERT INTO credit.journal(journal_id,operation_id,operation_leg,event_type,business_date,occurred_at) VALUES(%s,%s,'DRAWDOWN','CREDIT_DRAWDOWN',CURRENT_DATE,clock_timestamp())",(uuid4(),uuid4()))
    assert 'CREDIT_DRAWDOWN_WRITE_FORBIDDEN' in str(error.value)
    assert totals(conn,d)==(0,0,0)


@pytest.mark.parametrize('same_key,amounts,expected',[(True,(600000,600000),600000),
                                                 (False,(600000,600000),600000),
                                                 (False,(300000,400000),700000)])
def test_independent_connection_request_races(same_key,amounts,expected):
    with connection('credit_owner') as owner:d=seed(owner)
    state={};started=threading.Event()
    def competitor():
        with connection() as conn:
            conn.execute("SET LOCAL lock_timeout='5s'")
            state['pid']=conn.execute('SELECT pg_backend_pid()').fetchone()[0];started.set()
            try:
                r=call(conn,d,amounts[1],'first' if same_key else 'second');conn.commit();return r
            except psycopg.Error as error:conn.rollback();return str(error)
    with connection() as first,ThreadPoolExecutor(max_workers=1) as pool:
        initial=call(first,d,amounts[0],'first')
        future=pool.submit(competitor);assert started.wait(3);wait_for_lock(state['pid']);first.commit()
        result=future.result(timeout=7)
        if same_key:assert result['operation_id']==initial['operation_id']
        elif expected==600000:assert 'CREDIT_INSUFFICIENT_CREDIT_LIMIT' in result
        else:assert result['principal_after']==700000
    with connection() as conn:
        assert totals(conn,d)==(expected,expected,1 if expected==600000 else 2)


def test_independent_contracts_execute_without_sharing_balances():
    with connection('credit_owner') as owner:a,b=seed(owner),seed(owner)
    def worker(d):
        with connection() as conn:return call(conn,d,123,'independent')['principal_after']
    with ThreadPoolExecutor(max_workers=2) as pool:assert list(pool.map(worker,[a,b]))==[123,123]


def test_account_lock_wait_rechecks_observation_after_the_wait():
    with connection('credit_owner') as owner:
        d=seed(owner)
        owner.execute("UPDATE credit.drawdown_eligibility SET observed_at=clock_timestamp()-interval '61 seconds' WHERE member_id=%s",(d['member'],))
    started=threading.Event();state={}
    def worker():
        with connection() as conn:
            state['pid']=conn.execute('SELECT pg_backend_pid()').fetchone()[0];started.set()
            try:call(conn,d,1,'expired-after-wait');return 'WRONG_SUCCESS'
            except psycopg.Error as error:return str(error)
    with connection('credit_owner') as blocking,ThreadPoolExecutor(max_workers=1) as pool:
        blocking.execute('SELECT account_id FROM credit.customer_account WHERE account_id=%s FOR UPDATE',(d['account'],))
        # Already stale, but validation must wait until this account lock is released.
        future=pool.submit(worker);assert started.wait(3);wait_for_lock(state['pid']);blocking.commit()
        assert 'CREDIT_ELIGIBILITY_EXPIRED' in future.result(timeout=7)
