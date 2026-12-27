"""Windows CMD supervisor: only isolated credit API/AI children; DPAPI secrets, no secret argv."""
import json,os,subprocess,sys,socket
from pathlib import Path
from pg_runtime import ROOT,LOCAL,dpapi,start,NO_WINDOW
from demo import load,launch,observe,safe_local

AUTH=LOCAL/'analysis-auth.dpapi'

def environment():
    import secrets
    safe_local(AUTH)
    if os.getenv('CREDIT_API_PORT','18080')!='18080' or os.getenv('CREDIT_AI_PORT','18000')!='18000':raise RuntimeError('ANALYSIS_REQUIRES_DEDICATED_PORT_PLAN')
    if not AUTH.exists():
        with AUTH.open('xb') as f:f.write(dpapi(json.dumps({'python':secrets.token_urlsafe(40),'worker':secrets.token_urlsafe(40)}).encode()))
    data=json.loads(dpapi(AUTH.read_bytes(),decrypt=True))
    env={k:v for k,v in os.environ.items() if not k.startswith(('CREDIT_DB_','CREDIT_MIGRATION_','CREDIT_TEST_OWNER_','PGPASSWORD','DATABASE_URL'))}
    env.update(CREDIT_AI_ENABLED='true',CREDIT_AI_LOCAL_DIRECT='true',CREDIT_AI_SERVICE_TOKEN=data['python'],CREDIT_ANALYSIS_WORKER_PASSWORD=data['worker'],CREDIT_ANALYSIS_TRANSPORT='direct-local',CREDIT_ANALYSIS_REDIS_ENABLED='false')
    return env

def launch_ai(env):
    env=dict(env);env.pop('CREDIT_ANALYSIS_WORKER_PASSWORD',None)
    with socket.socket() as probe:probe.bind(('127.0.0.1',18000))
    with (LOCAL/'analysis-ai.log').open('ab') as log:
        return subprocess.Popen([str(ROOT/'credit-ai/.venv/Scripts/python.exe'),'-B','-m','credit_ai'],cwd=ROOT/'credit-ai',env=env,stdin=subprocess.DEVNULL,stdout=log,stderr=subprocess.STDOUT,creationflags=NO_WINDOW)

def main():
    command=sys.argv[1] if len(sys.argv)>1 else 'run'
    if command=='train':
        import shutil
        from uuid import uuid4
        artifacts=ROOT/'.local/credit-risk'
        if artifacts.exists():shutil.copytree(artifacts,LOCAL/('credit-risk-before-'+str(uuid4())))
        subprocess.run([str(ROOT/'credit-ai/.venv/Scripts/python.exe'),'-B','-m','credit_ai.train'],cwd=ROOT/'credit-ai',check=True);return
    if not (ROOT/'.local/credit-risk/evaluation.json').exists():raise SystemExit('MODEL_MISSING: run database analysis_demo.py train first')
    env=environment()
    if '--redis' in sys.argv:
        env.update(CREDIT_ANALYSIS_TRANSPORT='redis',CREDIT_ANALYSIS_REDIS_ENABLED='true')
        probe=subprocess.run([str(ROOT/'credit-ai/.venv/Scripts/python.exe'),'-B','-c',"import redis; redis.Redis(host='127.0.0.1',port=16380,socket_connect_timeout=2).ping()"],cwd=ROOT/'credit-ai',env=env,capture_output=True,creationflags=NO_WINDOW)
        if probe.returncode:raise SystemExit('DEDICATED_REDIS_UNAVAILABLE: use direct-local run; no installation performed')
    check=subprocess.run([str(ROOT/'credit-ai/.venv/Scripts/python.exe'),'-B','-c','from credit_ai.inference import load_model; load_model()'],cwd=ROOT/'credit-ai',env=env,capture_output=True,creationflags=NO_WINDOW)
    if check.returncode:raise SystemExit('MODEL_NOT_READY: install analysis requirements or run analysis_demo.py train; no service started')
    if command=='worker':
        env['CREDIT_ANALYSIS_REDIS_ENABLED']='true'
        subprocess.run([str(ROOT/'credit-ai/.venv/Scripts/python.exe'),'-B','-m','credit_ai.worker'],cwd=ROOT/'credit-ai',env=env,check=True);return
    if command=='ai':
        # Service-only command: never call start/load/observe/launch or create a TEST principal.
        allowed={'PATH','SYSTEMROOT','WINDIR','TEMP','TMP','USERPROFILE','APPDATA','LOCALAPPDATA','COMSPEC','PATHEXT'}
        ai_env={k:v for k,v in env.items() if k.upper() in allowed or k.startswith(('CREDIT_AI_','CREDIT_ANALYSIS_'))}
        process=launch_ai(ai_env)
        try:process.wait()
        finally:
            if process.poll() is None:process.terminate();process.wait(timeout=15)
        return
    if command!='run':raise RuntimeError('UNKNOWN_COMMAND')
    if '--ui' in sys.argv:
        if not (ROOT/'frontend/member-app/build/web/index.html').is_file() or not (ROOT/'frontend/staff-web/node_modules/vite/bin/vite.js').is_file():
            raise RuntimeError('BUILD_UI_AND_INSTALL_STAFF_DEPENDENCIES_FIRST')
        for port in [14000,15173]:
            with socket.socket() as probe:probe.bind(('127.0.0.1',port))
    env.setdefault('CREDIT_FINANCE_SCHEDULER_ENABLED','false' if '--check' in sys.argv else 'true')
    start();values=load();observe(values);os.environ.update(env)
    children=[]
    try:
        children.append(launch_ai(env));children.append(launch(values))
        if '--ui' in sys.argv:
            ui_env={k:v for k,v in os.environ.items() if not k.startswith(('CREDIT_','SPRING_','AWS_','PGPASSWORD','DATABASE_URL'))}
            for directory,args in [('member-app',['node','serve.mjs']),('staff-web',['node','node_modules/vite/bin/vite.js','--host','127.0.0.1','--port','15173','--strictPort'])]:
                with (LOCAL/('ui-'+directory+'.log')).open('ab') as log:
                    children.append(subprocess.Popen(args,cwd=ROOT/'frontend'/directory,env=ui_env,stdin=subprocess.DEVNULL,stdout=log,stderr=subprocess.STDOUT,creationflags=NO_WINDOW))
        if '--redis' in sys.argv:
            with (LOCAL/'analysis-worker.log').open('ab') as log:
                children.append(subprocess.Popen([str(ROOT/'credit-ai/.venv/Scripts/python.exe'),'-B','-m','credit_ai.worker'],cwd=ROOT/'credit-ai',env=env,stdin=subprocess.DEVNULL,stdout=log,stderr=subprocess.STDOUT,creationflags=NO_WINDOW))
        print('Credit API 127.0.0.1:18080 + credit AI 127.0.0.1:18000; transport='+env['CREDIT_ANALYSIS_TRANSPORT']+'; Ctrl+C stops owned children only')
        if '--check' in sys.argv:
            import urllib.request,time
            for base in ['http://127.0.0.1:18080','http://127.0.0.1:18000']+(['http://127.0.0.1:14000','http://127.0.0.1:15173'] if '--ui' in sys.argv else []):
                for attempt in range(150):
                    if any(p.poll() is not None for p in children):raise RuntimeError('CHILD_STARTUP_FAILED')
                    try:
                        with urllib.request.urlopen(base+('/' if ':14000' in base or ':15173' in base else '/health'),timeout=1) as response:
                            if response.status==200:break
                    except Exception:time.sleep(.1)
                else:raise RuntimeError('CHILD_STARTUP_TIMEOUT')
            with urllib.request.urlopen('http://127.0.0.1:18000/health/ready',timeout=5) as response:
                if response.status!=200:raise RuntimeError('MODEL_NOT_READY')
            if '--browser-check' in sys.argv:
                subprocess.run(['node','browser-check.mjs'],cwd=ROOT/'frontend/staff-web',check=True,creationflags=NO_WINDOW)
            print('OWNED_SERVICES_CHECK_PASS; direct model ready; Redis not tested');return
        while all(p.poll() is None for p in children):
            import time
            time.sleep(.5)
    except KeyboardInterrupt:pass
    finally:
        for child in children:
            if child.poll() is None:child.terminate();child.wait(timeout=15)
        print('Stopped owned credit children; PostgreSQL and data preserved')

if __name__=='__main__':
    try:main()
    except Exception as e:raise SystemExit('CREDIT_ANALYSIS_DEMO_FAILED '+type(e).__name__+' (details withheld)') from None
