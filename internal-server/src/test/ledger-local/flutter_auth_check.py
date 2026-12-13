"""Flutter HTTP -> isolated Spring JWT -> real mTLS/password/Redis/PG integration.

Controls can only change this runner's freshly-created databases/Redis. No live services.
"""
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
import os
from pathlib import Path
import re
import secrets
import subprocess
import threading
import time


def exercise_flutter_auth(root, directory, edge, customer, other, redis, sql, internal, external):
    if os.environ.get('FINK_RECIPIENT_PROBE') == '1':
        from recipient_check import exercise_recipients
        return exercise_recipients(directory,edge,customer,other,redis,sql,internal,external)
    key = secrets.token_urlsafe(32)
    failures = 'fink:ledger:account-auth:{7:1}:failures'
    verifying = 'fink:ledger:account-auth:{7:1}:verifying'
    def restore_store():
        redis.client.execute_command('ACL', 'SETUSER', 'default', '+eval', '+evalsha')
    def restore_copy():
        sql(external, 'DROP TRIGGER IF EXISTS flutter_copy_fail ON ledger; DROP FUNCTION IF EXISTS flutter_copy_fail();')
    class Control(BaseHTTPRequestHandler):
        def do_POST(self):
            if self.headers.get('X-Fixture-Control') != key:
                self.send_error(403)
                return
            action = self.path
            result = {}
            try:
                if action == '/unlock':
                    redis.client.delete(failures, verifying)
                elif action == '/lookup-reset':
                    for candidate in redis.client.scan_iter('fink:recipient-lookup:{7}:*'):
                        redis.client.delete(candidate)
                elif action == '/lookup-limit':
                    redis.client.set('fink:recipient-lookup:{7}:minute:'+str(int(time.time())//60),10,ex=61)
                elif action == '/busy':
                    redis.client.set(verifying, 'another-fixture-verifier', px=30000)
                elif action == '/store-fail':
                    redis.client.execute_command('ACL', 'SETUSER', 'default', '-eval', '-evalsha')
                elif action == '/store-restore':
                    restore_store()
                elif action == '/copy-fail':
                    sql(external, "CREATE FUNCTION flutter_copy_fail() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN RAISE EXCEPTION 'isolated Flutter copy failure'; END; $$; CREATE TRIGGER flutter_copy_fail BEFORE INSERT ON ledger FOR EACH ROW EXECUTE FUNCTION flutter_copy_fail();")
                elif action == '/copy-restore':
                    restore_copy()
                elif action.startswith('/counts/'):
                    number = action.removeprefix('/counts/')
                    if not re.fullmatch(r'RQ-[A-Za-z0-9_-]{22}', number):
                        raise ValueError('fixture request number required')
                    tx = f"(SELECT tx_no FROM ledger_request_link WHERE request_no='{number}')"
                    result = dict(links=int(sql(internal, f"SELECT count(*) FROM ledger_request_link WHERE request_no='{number}'")),
                                  entries=int(sql(internal, f"SELECT count(*) FROM ledger WHERE tx_no={tx}")),
                                  copies=int(sql(external, f"SELECT count(*) FROM ledger WHERE tx_no=(SELECT result_tx_no FROM transfer WHERE request_no='{number}')")))
                else:
                    self.send_error(404)
                    return
                data = json.dumps(result).encode()
                self.send_response(200)
                self.send_header('Content-Type', 'application/json')
                self.send_header('Content-Length', str(len(data)))
                self.end_headers()
                self.wfile.write(data)
            except Exception:
                self.send_error(500, 'isolated control failed')
        def log_message(self, *_):
            pass
    server = ThreadingHTTPServer(('127.0.0.1', 0), Control)
    thread = threading.Thread(target=server.serve_forever, daemon=True)
    thread.start()
    try:
        flutter = Path(os.environ.get('FLUTTER_BIN', str(Path.home()/'AppData/Local/flutter-integration-11/flutter/bin/flutter.bat')))
        if not flutter.is_file():
            raise RuntimeError('Existing Flutter SDK not found; set FLUTTER_BIN')
        env = {**os.environ, 'FINK_AUTH_URL':f'http://127.0.0.1:{edge}',
               'FINK_AUTH_TOKEN':customer['Authorization'].removeprefix('Bearer '),
               'FINK_AUTH_OTHER_TOKEN':other['Authorization'].removeprefix('Bearer '),
               'FINK_AUTH_CONTROL_URL':f'http://127.0.0.1:{server.server_port}',
               'FINK_AUTH_CONTROL_KEY':key}
        log = root/'front/member-app/build/front03-auth-server.log'
        log.parent.mkdir(exist_ok=True)
        with log.open('w', encoding='utf8') as output:
            result = subprocess.run([str(flutter),'test','--no-pub','--reporter','expanded',
                                     'test/deposit_screens_server_test.dart' if os.environ.get('FINK_FRONT03C_SCREENS')=='1' else
                                     'test/transfer_screens_server_test.dart' if os.environ.get('FINK_FRONT03B_SCREENS')=='1' else 'test/transfer_authentication_server_test.dart',
                                     *(['--plain-name',os.environ['FINK_FRONT03B_TEST_FILTER']] if os.environ.get('FINK_FRONT03B_TEST_FILTER') else [])],
                                    cwd=root/'front/member-app', env=env, stdout=output, stderr=subprocess.STDOUT)
        tail = log.read_text('utf8').splitlines()[-25:]
        print('\n'.join(tail), flush=True)
        if result.returncode:
            raise RuntimeError('Actual Flutter authentication integration failed; see ignored build log')
        print('Actual Flutter HTTP + JWT + mTLS + BCrypt + isolated Redis/PostgreSQL integration passed', flush=True)
    finally:
        restore_store()
        restore_copy()
        server.shutdown()
        server.server_close()
        thread.join(timeout=5)
