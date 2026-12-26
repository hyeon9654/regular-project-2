"""V018 boundary-only tests in a newly-created temporary DB, never migrate the development DB."""
import json
from uuid import uuid4
from pathlib import Path
import psycopg
from psycopg import sql
from pg_runtime import connection,credentials,ROOT,LOCAL
import pg_runtime as pg
import socket
from contextlib import contextmanager

@contextmanager
def isolated_cluster():
 original_data=pg.DATA.resolve();folder=LOCAL/('phase094-cluster-'+uuid4().hex)
 assert folder.resolve().is_relative_to(LOCAL.resolve()) and not folder.exists()
 folder.mkdir();pg.LOCAL=folder;pg.DATA=folder/'pgdata';pg.SECRET_FILE=folder/'credentials.dpapi'
 with socket.socket() as probe:probe.bind(('127.0.0.1',0));pg.PORT=probe.getsockname()[1]
 assert pg.DATA.resolve()!=original_data and pg.PORT!=15432
 try:
  pg.initialize()
  with (pg.DATA/'postgresql.conf').open('a',encoding='utf-8') as f:f.write('\nport='+str(pg.PORT)+'\n')
  # New private cluster only; existing HBA/configuration is never touched.
  (pg.DATA/'pg_hba.conf').write_text('host all credit_owner 127.0.0.1/32 scram-sha-256\nhost all all 0.0.0.0/0 reject\nhost all all ::0/0 reject\n',encoding='utf-8')
  pg.run_pg([str(pg.PG_BIN/'pg_ctl.exe'),'-D',str(pg.DATA),'-l',str(folder/'server.log'),'-w','start']);pg.own_running_cluster()
  with connection('credit_owner','postgres',autocommit=True) as c:c.execute('CREATE ROLE fink_credit_app NOLOGIN')
  yield
 finally:
  if (pg.DATA/'postmaster.pid').exists():
   pg.own_running_cluster();pg.run_pg([str(pg.PG_BIN/'pg_ctl.exe'),'-D',str(pg.DATA),'-m','fast','-w','stop'])

def main():
 name='fink_credit_phase094_'+uuid4().hex
 created=False;checks=0
 def connect():
  c=psycopg.connect(host='127.0.0.1',port=pg.PORT,dbname=name,user='credit_owner',password=credentials()['credit_owner'])
  assert c.execute('SELECT current_database(),inet_server_port()').fetchone()==(name,pg.PORT);c.rollback();return c
 def denied(c,statement,args=()):
  nonlocal checks
  try:
   with c.transaction():c.execute(statement,args)
  except psycopg.Error:checks+=1;return
  raise AssertionError('Expected boundary rejection')
 try:
  with connection('credit_owner','postgres',autocommit=True) as admin:admin.execute(sql.SQL('CREATE DATABASE {}').format(sql.Identifier(name)));created=True
  with connect() as c:
   c.execute("CREATE SCHEMA credit;CREATE SCHEMA credit_guard;CREATE TABLE credit_guard.environment_marker(singleton boolean,project_code text);INSERT INTO credit_guard.environment_marker VALUES(true,'credit-extension-phase094-test');CREATE TABLE credit.fink_identity(identity_id uuid PRIMARY KEY,issuer text,kind text);CREATE TABLE credit.test_member(member_id uuid PRIMARY KEY,is_test boolean);CREATE TABLE credit.loan_contract(contract_id uuid PRIMARY KEY,member_id uuid REFERENCES credit.test_member)")
   c.execute((ROOT/'database/migrations/V018__fink_party_and_funding_boundary.sql').read_text(encoding='utf-8'))
   c.execute('GRANT USAGE ON SCHEMA credit TO fink_credit_app')
   actor,other,staff,cid,testcid=[uuid4() for _ in range(5)]
   c.execute("INSERT INTO credit.fink_identity VALUES(%s,'fink-server1','CUSTOMER'),(%s,'fink-server1','CUSTOMER'),(%s,'fink-server1','STAFF')",(actor,other,staff))
   first=c.execute('SELECT credit.enroll_fink_party(%s)',(actor,)).fetchone()[0];assert first==actor and c.execute('SELECT credit.enroll_fink_party(%s)',(actor,)).fetchone()[0]==actor;checks+=1
   denied(c,'SELECT credit.enroll_fink_party(%s)',(staff,))
   c.execute('INSERT INTO credit.test_member VALUES(%s,false),(%s,true)',(actor,other));c.execute('INSERT INTO credit.loan_contract VALUES(%s,%s),(%s,%s)',(cid,actor,testcid,other))
   c.execute('SELECT credit.enroll_fink_party(%s)',(other,))
   denied(c,'INSERT INTO credit.fink_contract_binding VALUES(%s,%s)',(testcid,other))
   denied(c,'INSERT INTO credit.fink_contract_binding VALUES(%s,%s)',(cid,other))
   c.execute('INSERT INTO credit.fink_contract_binding VALUES(%s,%s)',(cid,actor))
   c.execute("INSERT INTO credit.fink_account_binding(identity_id,external_account_id,observed_at,source,account_state) VALUES(%s,7,now(),'FINK_LIVE','ACTIVE'),(%s,8,now(),'FINK_LIVE','ACTIVE')",(actor,other))
   denied(c,"INSERT INTO credit.fink_account_binding(identity_id,external_account_id,observed_at,source,account_state) VALUES(%s,7,now(),'FINK_LIVE','ACTIVE')",(other,))
   denied(c,"INSERT INTO credit.fink_funding_intent(identity_id,contract_id,kind,request_key,amount,external_account_id) VALUES(%s,%s,'DRAW','other-owner',100,8)",(actor,cid))
   denied(c,"INSERT INTO credit.fink_funding_intent(identity_id,contract_id,kind,request_key,amount,external_account_id,state,remote_reference) VALUES(%s,%s,'DRAW','skip-state',100,7,'RECONCILED','unverified')",(actor,cid))
   q="INSERT INTO credit.fink_funding_intent(identity_id,contract_id,kind,request_key,amount,external_account_id) VALUES(%s,%s,'DRAW','request-one',%s,7) RETURNING intent_id"
   denied(c,q,(actor,cid,'1.5'))
   intent=c.execute(q,(actor,cid,100)).fetchone()[0]
   denied(c,q,(actor,cid,100))
   denied(c,"UPDATE credit.fink_funding_intent SET state='CREDIT_COMMITTED' WHERE intent_id=%s",(intent,))
   c.execute("UPDATE credit.fink_funding_intent SET state='REMOTE_UNKNOWN' WHERE intent_id=%s",(intent,))
   denied(c,"UPDATE credit.fink_funding_intent SET state='PREPARED' WHERE intent_id=%s",(intent,))
   c.execute("UPDATE credit.fink_funding_intent SET state='REMOTE_CONFIRMED',remote_reference='isolated-upstream' WHERE intent_id=%s",(intent,))
   denied(c,"UPDATE credit.fink_funding_intent SET remote_reference='other',state='CREDIT_COMMITTED' WHERE intent_id=%s",(intent,))
   c.execute("UPDATE credit.fink_funding_intent SET state='CREDIT_COMMITTED' WHERE intent_id=%s",(intent,));c.execute("UPDATE credit.fink_funding_intent SET state='RECONCILED' WHERE intent_id=%s",(intent,));checks+=1
   denied(c,'DELETE FROM credit.fink_funding_intent WHERE intent_id=%s',(intent,))
   c.execute('SET LOCAL ROLE fink_credit_app')
   denied(c,"UPDATE credit.fink_funding_intent SET state='PREPARED'")
   denied(c,'INSERT INTO credit.fink_account_binding(identity_id,external_account_id,observed_at,source,account_state) VALUES(%s,7,now(),\'FINK_LIVE\',\'ACTIVE\')',(actor,))
  (LOCAL/'phase094-isolated-results.json').write_text(json.dumps({'status':'PASS','checks':checks,'scope':'V018_BOUNDARY_ONLY_MINIMAL_BASE_FIXTURES','development_db_migrated':False}),encoding='utf-8')
  print('V018_TEMPORARY_BOUNDARY_PASS',checks,'checks; no development migration or real money')
 finally:
  if created:
   assert name.startswith('fink_credit_phase094_') and len(name)==53
   with connection('credit_owner','postgres',autocommit=True) as admin:admin.execute(sql.SQL('DROP DATABASE {}').format(sql.Identifier(name)))
if __name__=='__main__':
 try:
  with isolated_cluster():main()
 except Exception as e:
  cause=next((x for x in ['pg_hba.conf','permission denied','does not exist','Connection refused'] if x.lower() in str(e).lower()),'DETAILS_WITHHELD')
  raise SystemExit('PHASE094_ISOLATED_FAILED '+type(e).__name__+' '+cause) from None
