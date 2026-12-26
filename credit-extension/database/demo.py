"""Dedicated local demo launcher. No credentials/OTP on stdout, argv, HTTP, or plaintext files.

Windows DPAPI is scoped to the current Windows user. The existing database Python
environment is reused; this is neither a new installation nor the team AI venv.
"""
import ctypes
import json
import os
from pathlib import Path
import re
import secrets
import socket
import subprocess
import sys
from uuid import UUID, uuid4

from pg_runtime import ROOT, LOCAL, NO_WINDOW, dpapi, credentials, connection

DEMO_FILE=LOCAL/'demo-credentials.dpapi'
OUTBOX=LOCAL/'demo-otp'


def safe_local(path):
    p=path.resolve()
    if not p.is_relative_to(LOCAL.resolve()): raise RuntimeError('Local demo path rejected')
    for ancestor in [path,*path.parents]:
        if ancestor==ROOT: break
        if ancestor.is_symlink() or (hasattr(os.path,'isjunction') and os.path.isjunction(ancestor)):
            raise RuntimeError('Linked demo path rejected')
    return p


def load():
    safe_local(DEMO_FILE)
    return json.loads(dpapi(DEMO_FILE.read_bytes(),decrypt=True))


def setup(new=False):
    LOCAL.mkdir(exist_ok=True); safe_local(DEMO_FILE)
    if DEMO_FILE.exists() and not new:
        load(); print('Demo credentials already exist; no data changed'); return
    values={name:{'id':str(uuid4()),'password':secrets.token_urlsafe(36)} for name in ['customer','other','staff']}
    values['pepper']=secrets.token_urlsafe(48)
    with connection('credit_owner') as c:
        for name in ['customer','other','staff']:
            actor=values[name]['id']; staff=name=='staff'
            c.execute('INSERT INTO credit.test_member(member_id,display_name) VALUES(%s,%s)',(actor,'PHASE04_DEMO_'+name+'_'+UUID(actor).hex))
            c.execute('INSERT INTO credit.demo_principal VALUES(%s,%s,%s)',(actor,'STAFF' if staff else 'CUSTOMER',staff))
            if not staff:
                c.execute("INSERT INTO credit.drawdown_eligibility VALUES(%s,'CLEAR','CLEAR','CLEAR','CLEAR',true,clock_timestamp(),'TEST_FIXTURE')",(actor,))
    encrypted=dpapi(json.dumps(values).encode('utf-8'))
    if DEMO_FILE.exists():
        archive=LOCAL/'demo-sessions'; archive.mkdir(exist_ok=True); safe_local(archive)
        (archive/(str(uuid4())+'.dpapi')).write_bytes(DEMO_FILE.read_bytes())
    DEMO_FILE.write_bytes(encrypted)
    print('Created independent demo principals; previous rows and encrypted sessions preserved')


def observe(values=None):
    values=values or load()
    with connection('credit_owner') as c:
        for name in ['customer','other']:
            # Explicit fixture observation only. Never clears restrictions or unknown fields.
            count=c.execute("UPDATE credit.drawdown_eligibility SET observed_at=clock_timestamp() WHERE member_id=%s AND source_kind='TEST_FIXTURE'",(values[name]['id'],)).rowcount
            if count!=1: raise RuntimeError('Demo fixture observation missing')


def clearance(contract):
    cid=UUID(contract); values=load()
    with connection('credit_owner') as c:
        if not c.execute("SELECT 1 FROM credit.loan_application WHERE contract_id=%s AND member_id=%s AND status='ACTIVATED'",(cid,values['customer']['id'])).fetchone():
            raise RuntimeError('Only this demo session contract is allowed')
        c.execute("INSERT INTO credit.repayment_clearance VALUES(%s,'NONE','CLEAR','TEST_FIXTURE') ON CONFLICT(contract_id) DO NOTHING",(cid,))
    print('Explicit test-only priority debt/funding fixture recorded; existing clearance was not overwritten')


def deliver(challenge):
    cid=UUID(challenge); code=sys.stdin.read(16)
    if not re.fullmatch(r'[0-9]{6}',code): raise RuntimeError('Invalid demo delivery')
    OUTBOX.mkdir(exist_ok=True); safe_local(OUTBOX)
    target=OUTBOX/(str(cid)+'.dpapi'); safe_local(target)
    with target.open('xb') as f: f.write(dpapi(code.encode('ascii')))


def otp_value(challenge):
    target=OUTBOX/(str(UUID(challenge))+'.dpapi'); safe_local(target)
    return dpapi(target.read_bytes(),decrypt=True).decode('ascii')


def clipboard(value):
    kernel=ctypes.windll.kernel32; user=ctypes.windll.user32
    kernel.GetConsoleWindow.restype=ctypes.c_void_p
    user.OpenClipboard.argtypes=[ctypes.c_void_p]
    owner=kernel.GetConsoleWindow()
    # A NULL clipboard owner can make SetClipboardData fail after EmptyClipboard.
    # This CLI is deliberately restricted to the user's interactive Windows CMD.
    if not owner: raise RuntimeError('Use an interactive Windows CMD for clipboard commands')
    kernel.GlobalAlloc.restype=ctypes.c_void_p; kernel.GlobalLock.restype=ctypes.c_void_p
    kernel.GlobalLock.argtypes=[ctypes.c_void_p]; kernel.GlobalUnlock.argtypes=[ctypes.c_void_p]
    kernel.GlobalFree.argtypes=[ctypes.c_void_p]; user.SetClipboardData.argtypes=[ctypes.c_uint,ctypes.c_void_p]
    user.SetClipboardData.restype=ctypes.c_void_p
    payload=(value+'\0').encode('utf-16-le'); handle=kernel.GlobalAlloc(0x0042,len(payload))
    if not handle: raise RuntimeError('Clipboard allocation failed')
    pointer=kernel.GlobalLock(handle)
    if not pointer: kernel.GlobalFree(handle); raise RuntimeError('Clipboard lock failed')
    ctypes.memmove(pointer,payload,len(payload)); kernel.GlobalUnlock(handle)
    if not user.OpenClipboard(owner): kernel.GlobalFree(handle); raise RuntimeError('Clipboard unavailable')
    try:
        if not user.EmptyClipboard() or not user.SetClipboardData(13,handle):
            kernel.GlobalFree(handle); raise RuntimeError('Clipboard write failed')
    finally: user.CloseClipboard()
    print('Copied secret to Windows clipboard; paste only into the intended local test field and clear afterwards')


def server_env(values):
    port=int(os.environ.get('CREDIT_API_PORT','18080'))
    if port<1024 or port>65535: raise RuntimeError('Invalid local API port')
    with socket.socket() as probe: probe.bind(('127.0.0.1',port))
    # Validate dedicated DB identity/marker before handing the app its least-privileged password.
    with connection(): pass
    env=dict(os.environ,SPRING_PROFILES_ACTIVE='local-demo',CREDIT_LOCAL_DEMO_ENABLED='true',
        CREDIT_INFRASTRUCTURE_ENABLED='true',CREDIT_DB_ENABLED='true',CREDIT_REDIS_ENABLED='false',
        CREDIT_DB_PORT='15432',CREDIT_DB_URL='jdbc:postgresql://127.0.0.1:15432/fink_credit_dev',
        CREDIT_DB_PASSWORD=credentials()['fink_credit_app'],CREDIT_MIGRATIONS_ENABLED='false',
        CREDIT_DEMO_ROOT=str(ROOT),CREDIT_DEMO_OTP_PEPPER=values['pepper'],CREDIT_API_PORT=str(port))
    for name in ['customer','other','staff']:
        env['CREDIT_DEMO_'+name.upper()+'_ID']=values[name]['id']
        env['CREDIT_DEMO_'+name.upper()+'_PASSWORD']=values[name]['password']
    return env


def launch(values):
    env=server_env(values)
    log=(LOCAL/'demo-server.log').open('ab')
    try:
        process=subprocess.Popen(['C:/Program Files/Eclipse Adoptium/jdk-17.0.20.101-hotspot/bin/java.exe','-jar',
            str(ROOT/'credit-api/build/libs/credit-api-0.0.1-SNAPSHOT.jar')],env=env,
            stdin=subprocess.DEVNULL,stdout=log,stderr=subprocess.STDOUT,creationflags=NO_WINDOW)
    finally: log.close()
    return process


def run():
    os.environ.setdefault('CREDIT_FINANCE_SCHEDULER_ENABLED','true')
    values=load(); observe(values); process=launch(values)
    print('Local credit demo starting on 127.0.0.1:'+os.environ.get('CREDIT_API_PORT','18080')+'; Ctrl+C stops only this server')
    try:
        code=process.wait()
        if code: raise RuntimeError('Demo server stopped; inspect local log without sharing secrets')
    except KeyboardInterrupt:
        process.terminate(); process.wait(timeout=15)
        print('Stopped this demo server; dedicated PostgreSQL and all data preserved')


def main():
    cmd=sys.argv[1]
    if cmd=='setup': setup('--new-session' in sys.argv[2:])
    elif cmd=='run': run()
    elif cmd=='observe': observe(); print('Refreshed explicit demo fixture timestamps only (valid for less than 60 seconds)')
    elif cmd=='credential' and sys.argv[2] in ['customer','other','staff']: clipboard(load()[sys.argv[2]]['password'])
    elif cmd=='otp': clipboard(otp_value(sys.argv[2]))
    elif cmd=='clear-priority' and len(sys.argv)==4 and sys.argv[3]=='--confirm-no-priority-debt': clearance(sys.argv[2])
    elif cmd=='deliver': deliver(sys.argv[2])
    elif cmd=='clear-clipboard': clipboard('')
    else: raise RuntimeError('Unknown demo command')


if __name__=='__main__':
    try: main()
    except Exception as e:
        print('CREDIT_DEMO_FAILED',type(e).__name__,'(details withheld)'); raise SystemExit(1) from None
