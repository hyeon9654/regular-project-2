"""Windows: python internal-server/src/test/ledger-local/run.py [--postman]
격리 PostgreSQL과 테스트 전용 Spring 진입점 두 개를 실행한다. 일반 JAR 검증과 구분한다."""
import argparse
import base64
import hashlib
import hmac
from http.client import HTTPConnection
import json
import os
from pathlib import Path
import secrets
import socket
import subprocess
import tempfile
import threading
import time
import uuid
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from contextlib import ExitStack
from concurrent.futures import ThreadPoolExecutor
from xml.etree import ElementTree

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[3]
PG = Path(os.environ.get("PG_BIN", r"C:\Program Files\PostgreSQL\18\bin"))
INTERNAL = "fink_api0201_test"
EXTERNAL = "fink_transfer_test"
LOCAL = "127.0.0.1"


def free_port():
    with socket.socket() as sock:
        sock.bind((LOCAL, 0))
        return sock.getsockname()[1]


def jwt(secret, member):
    def encode(value):
        return base64.urlsafe_b64encode(value).decode().rstrip("=")

    header = encode(b'{"alg":"HS256","typ":"JWT"}')
    claims = encode(json.dumps(dict(sub=str(member), role="CUSTOMER", iat=int(time.time()),
                                    exp=int(time.time()) + 1800)).encode())
    data = (header + "." + claims).encode()
    return data.decode() + "." + encode(hmac.digest(secret, data, hashlib.sha256))


def http(port, method, path, body=None, headers=None):
    conn = HTTPConnection(LOCAL, port, timeout=12)
    try:
        payload = None if body is None else json.dumps(body, ensure_ascii=False).encode()
        conn.request(method, path, payload, {"Content-Type": "application/json", **(headers or {})})
        response = conn.getresponse()
        raw = response.read()
        return response.status, json.loads(raw) if raw else {}
    finally:
        conn.close()


class LossProxy(BaseHTTPRequestHandler):
    """Drop only the first successful response for RQ-LOST, after consuming the upstream response."""
    def do_GET(self):
        upstream = HTTPConnection(LOCAL, self.server.core, timeout=10)
        try:
            upstream.request("GET", self.path, headers={k: self.headers[k] for k in ("Authorization", "X-Fink-Member")})
            response = upstream.getresponse()
            self.send_response(response.status)
            self.send_header("Content-Type", "application/json")
            self.end_headers()
            self.wfile.write(response.read())
        finally:
            upstream.close()

    def do_POST(self):
        if self.headers.get("Transfer-Encoding", "").lower() == "chunked":
            chunks = []
            while True:
                size = int(self.rfile.readline().split(b";")[0].strip(), 16)
                if size == 0:
                    self.rfile.readline()
                    break
                chunks.append(self.rfile.read(size))
                self.rfile.read(2)
            data = b"".join(chunks)
        else:
            data = self.rfile.read(int(self.headers["Content-Length"]))
        upstream = HTTPConnection(LOCAL, self.server.core, timeout=10)
        try:
            upstream.request("POST", self.path, data, {k: self.headers[k] for k in
                             ("Authorization", "Content-Type", "X-Fink-Member")})
            response = upstream.getresponse()
            result = response.read()
            if response.status == 200 and json.loads(data)["requestNo"] == "RQ-LOST" and not self.server.dropped:
                self.server.dropped = True
                self.close_connection = True
                return
            self.send_response(response.status)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(result)))
            self.end_headers()
            self.wfile.write(result)
        finally:
            upstream.close()

    def log_message(self, *_):
        pass


def run(postman):
    if not (PG / "initdb.exe").exists():
        raise RuntimeError("Set PG_BIN to the PostgreSQL bin directory.")
    env = dict(os.environ, PGCLIENTENCODING="UTF8", PGPASSWORD=secrets.token_urlsafe(36))
    env.setdefault("GRADLE_USER_HOME", str(Path.home() / ".gradle"))
    java = Path(env["JAVA_HOME"]) / "bin/java.exe"
    if not java.exists():
        raise RuntimeError("Set JAVA_HOME to a Java 17 JDK.")
    # Distinct, randomly generated credentials for each server and database role.
    app1, app2, credential = (secrets.token_urlsafe(36) for _ in range(3))
    key = secrets.token_bytes(32)
    ports = set()
    while len(ports) < 3:
        ports.add(free_port())
    pg, core, edge = ports

    with tempfile.TemporaryDirectory(prefix="fink-ledger-local-") as directory, ExitStack() as stack:
        temp = Path(directory).resolve()
        cluster = temp / "pgdata"
        env.update(FINK_LEDGER_TEST_PG_PORT=str(pg), FINK_LEDGER_TEST_ADMIN_PASSWORD=env["PGPASSWORD"],
                   FINK_LEDGER_TEST_APP_PASSWORD=app1, FINK_LEDGER_FIXTURE_ID=str(uuid.uuid4()))
        def pg_cmd(name, *args, **kwargs):
            return subprocess.run([str(PG / (name + ".exe")), *map(str, args)], env=env, check=True, **kwargs)

        def sql(db, script):
            # Suppress failed SQL text as the bootstrap statements contain ephemeral passwords.
            result = subprocess.run([str(PG / "psql.exe"), "-X", "-qAt", "-v", "ON_ERROR_STOP=1", "-h", LOCAL,
                                     "-p", str(pg), "-U", "fink_test_admin", "-d", db], env=env,
                                    input=script, capture_output=True, encoding="utf8")
            if result.returncode:
                line = next((s for s in result.stderr.splitlines() if "ERROR:" in s), "fixture SQL failed")
                raise RuntimeError(line.replace(app1, "***").replace(app2, "***"))
            return result.stdout.strip()

        password_file = temp / "init-password"
        password_file.write_text(env["PGPASSWORD"], encoding="ascii")
        pg_cmd("initdb", "-D", cluster, "-U", "fink_test_admin", "-A", "scram-sha-256", "--encoding=UTF8",
               "--locale=C", "--pwfile", password_file, stdout=subprocess.DEVNULL)
        password_file.unlink()
        pg_cmd("pg_ctl", "-D", cluster, "-l", temp / "postgres.log", "-o", f"-h {LOCAL} -p {pg}", "-w", "start")
        stack.callback(pg_cmd, "pg_ctl", "-D", cluster, "-m", "fast", "-w", "stop")
        if Path(sql("postgres", "SHOW data_directory")).resolve() != cluster:
            raise RuntimeError("Unexpected database cluster")
        sql("postgres", f"CREATE ROLE fink_ledger_app LOGIN PASSWORD '{app1}';\n"
                        f"CREATE ROLE fink_transfer_app LOGIN PASSWORD '{app2}';\n"
                        f"CREATE DATABASE {INTERNAL};\nCREATE DATABASE {EXTERNAL};\n"
                        f"REVOKE CONNECT ON DATABASE {INTERNAL}, {EXTERNAL} FROM PUBLIC;\n"
                        f"GRANT CONNECT ON DATABASE {INTERNAL} TO fink_ledger_app;\n"
                        f"GRANT CONNECT ON DATABASE {EXTERNAL} TO fink_transfer_app;")

        sql(INTERNAL, "CREATE TABLE fink_fixture_owner(run_id uuid PRIMARY KEY);"
                      f"INSERT INTO fink_fixture_owner VALUES ('{env['FINK_LEDGER_FIXTURE_ID']}');")

        def build(module, package):
            project = ROOT / module
            cp = temp / (module + ".classpath")
            wrapped = subprocess.run([str(project / "gradlew.bat"), "-p", str(project), "--console=plain",
                                      "-I", str(HERE / "classpath.gradle"), "test", "--tests", package + ".*",
                                      "--rerun-tasks", "ledgerLocalClasspath"], cwd=project,
                                     env={**env, "FINK_LOCAL_CLASSPATH": str(cp)}, capture_output=True)
            if wrapped.returncode:
                print(wrapped.stdout.decode(errors="replace")[-3000:], flush=True)
                print(wrapped.stderr.decode(errors="replace")[-3000:], flush=True)
                raise RuntimeError(module + " Gradle test/build failed")
            totals = {k: 0 for k in ("tests", "failures", "errors", "skipped")}
            for report in (project / "build/test-results/test").glob("TEST-" + package + ".*.xml"):
                suite = ElementTree.parse(report).getroot()
                for k in totals:
                    totals[k] += int(suite.get(k, 0))
            print(module, totals, flush=True)
            if totals["tests"] == 0 or totals["skipped"] or totals["errors"] or totals["failures"]:
                raise RuntimeError("Incomplete test suite")
            return cp.read_text(encoding="utf8").strip()

        internal_cp = build("internal-server", "internal.ledger")
        external_cp = build("external-server", "external.transfer")
        sql(INTERNAL, (ROOT / "internal-server/src/test/resources/ledger-test-schema.sql").read_text("utf8"))
        sql(INTERNAL, (ROOT / "internal-server/src/test/resources/ledger-request-link-proposal.sql").read_text("utf8"))
        sql(INTERNAL, """INSERT INTO ledger(tx_no,account_id,entry_type,amount,balance_after,created_at)
            VALUES ('TX-open-2',2,'입금',500,500,CURRENT_TIMESTAMP);
            CREATE TABLE test_deposit_approval(reference varchar(100) PRIMARY KEY, member_id bigint NOT NULL,
                account_id bigint NOT NULL REFERENCES account, amount numeric(18,0) NOT NULL CHECK(amount>0));
            INSERT INTO test_deposit_approval VALUES ('APPROVAL-LOCAL',7,1,300),('APPROVAL-POSTMAN',7,1,300);
            GRANT SELECT ON test_deposit_approval TO fink_ledger_app;""")
        sql(EXTERNAL, (ROOT / "external-server/src/test/resources/transfer-local-schema.sql").read_text("utf8"))
        proxy = ThreadingHTTPServer((LOCAL, 0), LossProxy)
        proxy.core, proxy.dropped = core, False
        threading.Thread(target=proxy.serve_forever, daemon=True).start()
        stack.callback(proxy.server_close)
        stack.callback(proxy.shutdown)

        def start(cp, main, port, db, user, password, extra):
            argsfile = temp / (db + ".args")
            # Windows Java 17 런처는 인자 파일의 클래스패스를 Windows 코드 페이지로 읽는다.
            argsfile.write_text('-cp\n"' + cp.replace("\\", "/") + '"\n' + main, encoding="mbcs")
            log = stack.enter_context(open(temp / (db + ".log"), "wb"))
            # Application processes receive only their own DB password. Avoid inheriting admin/test credentials.
            appenv = {k: v for k, v in os.environ.items() if not k.startswith(("FINK_", "SPRING_", "PG", "JWT_", "SMS_"))}
            appenv.update(SPRING_DATASOURCE_PASSWORD=password, FINK_LOCAL_SERVICE_SECRET=credential, **extra)
            cmd = [str(java), "-Dfile.encoding=UTF-8", "@" + str(argsfile), "--server.address=" + LOCAL,
                   "--server.port=" + str(port), "--spring.config.location=optional:classpath:/ledger-local-empty.properties",
                   "--spring.sql.init.mode=never", "--spring.jpa.hibernate.ddl-auto=none", "--spring.jpa.open-in-view=false",
                   "--spring.datasource.url=jdbc:postgresql://" + LOCAL + ":" + str(pg) + "/" + db,
                   "--spring.datasource.username=" + user]
            proc = subprocess.Popen(cmd, cwd=temp, env=appenv, stdout=log, stderr=subprocess.STDOUT,
                                    creationflags=subprocess.CREATE_NO_WINDOW)
            def stop():
                if proc.poll() is None:
                    proc.terminate()
                    proc.wait(timeout=20)
            stack.callback(stop)
            for _ in range(150):
                if proc.poll() is not None:
                    details = (temp / (db + ".log")).read_text("utf8", errors="replace")
                    messages = [x for x in details.splitlines() if "Caused by:" in x or "Description:" in x]
                    raise RuntimeError(main + " startup failed: " + " ".join(messages[-3:]))
                try:
                    with socket.create_connection((LOCAL, port), timeout=.2):
                        return
                except OSError:
                    time.sleep(.25)
            raise RuntimeError(main + " startup timeout")

        start(internal_cp, "internal.ledger.LocalLedgerServer", core, INTERNAL, "fink_ledger_app", app1, {})
        start(external_cp, "external.transfer.LocalTransferServer", edge, EXTERNAL, "fink_transfer_app", app2,
              dict(FINK_LOCAL_CORE_PORT=str(proxy.server_port), JWT_SECRET=base64.b64encode(key).decode(),
                   JWT_ACCESS_TOKEN_TIME="15m", SMS_API_KEY="fixture", SMS_API_SECRET="fixture", SMS_FROM="000"))
        checks = exercise(edge, core, key, credential, sql, proxy)
        print(f"HTTP/PostgreSQL assertions passed: {checks}", flush=True)
        repair_checks = exercise_completion_failure(edge, key, sql)
        print(f"DB1 completion failure assertions passed: {repair_checks}", flush=True)
        new_account_checks = exercise_new_accounts(edge, core, key, credential, sql)
        print(f"New account assertions passed: {new_account_checks}", flush=True)
        if postman:
            subprocess.run(["clip.exe"], input=jwt(key, 7), text=True, check=True)
            print(f"Postman: http://127.0.0.1:{edge}/api/customer/transfers (customer 7 test JWT on clipboard).")
            input("Press Enter to stop both servers and discard this fixture. ")


def exercise(edge, core, key, credential, sql, proxy):
    # 서버1의 HTTP 응답과 두 DB의 저장 결과를 별도로 확인해 응답 유실·중복을 검증한다.
    checks = 0
    token = jwt(key, 7)
    customer = {"Authorization": "Bearer " + token}
    service = {"Authorization": "Basic " + base64.b64encode(("fink-external:" + credential).encode()).decode(),
               "X-Fink-Member": "7"}
    path = "/api/customer/transfers"
    internal = "/internal/ledger/accounts/1/"
    def expect(actual, expected, label):
        nonlocal checks
        if actual != expected:
            raise AssertionError(f"{label}: expected {expected!r}, got {actual!r}")
        checks += 1

    def post(number, kind, amount, **kwargs):
        return http(edge, "POST", path, dict(requestNo=number, accountId=1, requestType=kind, amount=amount,
                                             **kwargs), customer)
    expect(http(core, "GET", internal + "balance", headers={"X-Fink-Member":"7"})[0], 401, "unsigned service")
    expect(http(core, "GET", internal + "balance", headers=customer)[0], 401, "customer token on core")
    expect(http(edge, "GET", path + "?accountId=1")[0], 401, "customer login required")
    deposit_status, deposit = post("RQ-D", "입금", 300, depositReference="APPROVAL-LOCAL")
    expect(deposit_status, 200, "approved deposit")
    expect(bool(deposit["processedAt"]), True, "completed POST returns DB1 processedAt")
    expect(deposit["processedAt"] >= deposit["createdAt"], True, "completion follows receipt")
    expect(post("RQ-D", "입금", 300, depositReference="OTHER")[0], 409, "changed approval")
    expect(post("RQ-NO", "입금", 300, depositReference="UNAPPROVED")[0], 403, "unapproved deposit")
    expect(post("RQ-W", "출금", 100)[0], 200, "withdrawal")
    expect(post("RQ-LOST", "이체", 200, toAccountNo="110-2000")[0], 503, "lost response")
    expect(proxy.dropped, True, "loss occurred after successful core commit")
    lookup = path + "/RQ-LOST"
    pending = http(edge, "GET", lookup, headers=customer)[1]
    expect(pending["status"], "처리중", "unknown outcome")
    expect(pending["processedAt"], None, "pending GET has no processedAt")
    saved = http(core, "GET", internal + "requests/RQ-LOST", headers=service)[1]
    status, retry = post("RQ-LOST", "이체", 200, toAccountNo="110-2000")
    expect((status, retry["resultTxNo"]), (200, saved["txNo"]), "reconcile same transaction")
    expect(post("RQ-LOST", "이체", 201, toAccountNo="110-2000")[0], 409, "changed amount")
    completed = http(edge, "GET", lookup, headers=customer)[1]
    expect(completed["resultTxNo"], saved["txNo"], "DB1 receipt result")
    expect(completed["processedAt"], retry["processedAt"], "GET and POST return the saved completion time")
    expect(completed["createdAt"], pending["createdAt"], "recovery preserves receipt time")
    expect(sql(EXTERNAL, "SELECT processed_at >= created_at FROM transfer WHERE request_no='RQ-LOST'"),
           "t", "DB1 completion time satisfies team CHECK")
    expect(http(edge, "GET", lookup, headers={"Authorization":"Bearer " + jwt(key, 8)})[0], 404, "foreign request")
    expect(http(core, "GET", internal + "balance", headers=service)[1]["balanceAfter"], 1000, "source balance")
    expect(len(http(core, "GET", internal + "entries", headers=service)[1]), 4, "source history")
    expect(sql(INTERNAL, "SELECT balance_after FROM ledger WHERE account_id=2 ORDER BY entry_id DESC LIMIT 1"),
           "700", "recipient balance")
    expect(sql(INTERNAL, "SELECT count(*) FROM ledger WHERE amount > 0"), "6", "exact positive rows")
    expect(sql(INTERNAL, "SELECT count(*) FROM ledger_request_link"), "3", "only committed requests linked")
    expect(post("RQ-POOR", "출금", 99999)[0], 409, "insufficient funds")
    expect(http(edge, "GET", path + "/RQ-POOR", headers=customer)[1]["status"], "거절", "confirmed rejection")
    rejected = http(edge, "GET", path + "/RQ-POOR", headers=customer)[1]
    expect(bool(rejected["processedAt"]), True, "rejected GET returns processedAt")
    expect(post("RQ-POOR", "출금", 99999)[0], 409, "replay confirmed rejection")
    expect(http(edge, "GET", path + "/RQ-POOR", headers=customer)[1], rejected,
           "replayed rejection preserves both timestamps")
    expect(http(edge, "GET", path + "/accounts/1/balance", headers=customer)[1]["balanceAfter"], 1000, "customer balance")
    page = http(edge, "GET", path + "/accounts/1/entries?size=2", headers=customer)[1]
    expect([r["amount"] for r in page], [-200, -100], "customer signed history")
    expect(len(http(edge, "GET", path + "/accounts/1/entries?beforeEntryId=" + str(page[-1]["entryId"]),
                    headers=customer)[1]), 2, "customer next page")
    expect(http(edge, "GET", path + "/accounts/2/balance", headers=customer)[0], 404, "foreign balance")
    for amount in [0, -1, 1.2]:
        expect(post("RQ-INVALID", "출금", amount)[0], 400, "invalid amount")
    expect(post("RQ-SELF", "이체", 1, toAccountNo="110-1000")[0], 400, "same account")
    expect(post("RQ-MISSING", "이체", 1, toAccountNo="110-9999")[0], 404, "no such account")
    expect(sql(INTERNAL, "SELECT count(*) FROM ledger"), "6", "refusals append no entries")
    expect(http(edge, "GET", path + "/RQ-NO", headers=customer)[1]["status"], "거절", "unapproved deposit status")
    replay_status, replay = post("RQ-D", "입금", 300, depositReference="APPROVAL-LOCAL")
    expect(replay_status, 200, "replay completed deposit")
    expect(replay, deposit, "replayed success preserves both timestamps and the original result")
    # Both edge requests can reserve the same number. Any retry must converge on the original debit.
    def simultaneous():
        return post("RQ-PARALLEL", "출금", 10)[0]
    with ThreadPoolExecutor(max_workers=2) as pool:
        futures = [pool.submit(simultaneous) for _ in range(2)]
        statuses = [f.result() for f in futures]
    expect(all(status in (200, 503) for status in statuses), True, "parallel edge responses")
    expect(post("RQ-PARALLEL", "출금", 10)[0], 200, "parallel recovery")
    expect(sql(INTERNAL, "SELECT count(*) FROM ledger WHERE entry_type='출금' AND amount=10"), "1", "parallel debit once")
    expect(sql(EXTERNAL, "SELECT count(*) FROM transfer WHERE request_no='RQ-PARALLEL' AND status='완료'"),
           "1", "parallel receipt once")
    return checks


def exercise_completion_failure(edge, key, sql):
    customer = {"Authorization": "Bearer " + jwt(key, 7)}
    path = "/api/customer/transfers"
    checks = 0

    def expect(actual, expected, label):
        nonlocal checks
        if actual != expected:
            raise AssertionError(f"{label}: expected {expected!r}, got {actual!r}")
        checks += 1

    def latest_balance():
        return int(sql(INTERNAL, "SELECT balance_after FROM ledger WHERE account_id=1 ORDER BY entry_id DESC LIMIT 1"))

    def counts():
        return sql(INTERNAL, "SELECT (SELECT count(*) FROM ledger), (SELECT count(*) FROM ledger_request_link)")

    sql(EXTERNAL, """
        CREATE FUNCTION test_fail_completion() RETURNS trigger LANGUAGE plpgsql AS $$
        BEGIN
            RAISE EXCEPTION USING ERRCODE = '23514', MESSAGE = 'test-only completion failure';
        END
        $$;
        """)
    # 일반 트리거는 UPDATE에서, 지연된 제약 트리거는 UPDATE를 통과한 뒤 COMMIT에서 실패시킨다.
    for stage, trigger, amount in (
        ("UPDATE", "CREATE TRIGGER test_fail_completion BEFORE UPDATE ON transfer", 40),
        ("COMMIT", "CREATE CONSTRAINT TRIGGER test_fail_completion AFTER UPDATE ON transfer "
                   "DEFERRABLE INITIALLY DEFERRED", 50),
    ):
        number = "RQ-LOCAL-" + stage
        request = dict(requestNo=number, accountId=1, requestType="출금", amount=amount)
        before = latest_balance()
        before_entries, before_links = map(int, counts().split("|"))
        expected_counts = f"{before_entries + 1}|{before_links + 1}"
        sql(EXTERNAL, f"""
            {trigger} FOR EACH ROW WHEN (NEW.request_no = '{number}' AND NEW.status = '완료')
            EXECUTE FUNCTION test_fail_completion();
            """)
        try:
            status, body = http(edge, "POST", path, request, customer)
            print(f"DB1 {stage} failure: HTTP {status} {body.get('code')}", flush=True)
            expect((status, body.get("code"), body.get("message")),
                   (503, "RESULT_UNCONFIRMED", "거래 결과를 확인하려면 같은 요청번호와 내용으로 다시 요청하세요"),
                   f"{stage} initial response")
            posted = sql(INTERNAL, f"""
                SELECT l.tx_no, l.amount, l.balance_after
                FROM ledger_request_link r JOIN ledger l ON l.tx_no = r.tx_no
                WHERE r.request_no = '{number}' AND l.account_id = 1 AND l.entry_type = '출금'
                """).split("|")
            tx_no = posted[0]
            expect(posted[1:], [str(amount), str(before - amount)], f"{stage} committed withdrawal")
            expect(counts(), expected_counts, f"{stage} one ledger entry and one link")
            expect(sql(EXTERNAL, f"""
                SELECT t.status, t.result_tx_no IS NULL, i.rejection IS NULL, t.processed_at IS NULL
                FROM transfer t JOIN transfer_intent i USING (request_no) WHERE request_no = '{number}'
                """), "처리중|t|t|t", f"{stage} DB1 remains pending with no processed_at")
        finally:
            sql(EXTERNAL, "DROP TRIGGER test_fail_completion ON transfer")

        status, retry = http(edge, "POST", path, request, customer)
        expect((status, retry.get("status"), retry.get("resultTxNo")), (200, "완료", tx_no),
               f"{stage} retry returns original transaction")
        expect(sql(EXTERNAL, f"""
            SELECT status, result_tx_no, processed_at >= created_at FROM transfer WHERE request_no = '{number}'
            """), f"완료|{tx_no}|t", f"{stage} DB1 completion with a valid processed_at")
        expect(counts(), expected_counts, f"{stage} retry adds no ledger entry or link")
        expect(latest_balance(), before - amount, f"{stage} deducted only once")
    sql(EXTERNAL, "DROP FUNCTION test_fail_completion()")
    return checks


def exercise_new_accounts(edge, core, key, credential, sql):
    path = "/api/customer/transfers"
    owner = {"Authorization": "Bearer " + jwt(key, 9)}
    sender = {"Authorization": "Bearer " + jwt(key, 7)}
    service = {"Authorization": "Basic " + base64.b64encode(("fink-external:" + credential).encode()).decode(),
               "X-Fink-Member": "9"}
    checks = 0

    def expect(actual, expected, label):
        nonlocal checks
        if actual != expected:
            raise AssertionError(f"{label}: expected {expected!r}, got {actual!r}")
        checks += 1

    sql(INTERNAL, """INSERT INTO account(member_id, account_no, password_hash, created_at)
        VALUES (9,'110-4000','fixture',CURRENT_TIMESTAMP);
        INSERT INTO test_deposit_approval VALUES ('APPROVAL-FIRST',9,3,300);""")
    sql(EXTERNAL, "INSERT INTO account VALUES (4,9)")
    for account in (3, 4):
        status, body = http(edge, "GET", f"{path}/accounts/{account}/balance", headers=owner)
        expect((status, body.get("accountId"), body.get("balanceAfter"), body.get("entryId"), body.get("txNo")),
               (200, account, 0, None, None), "owned account starts with no transaction number")
        expect(http(edge, "GET", f"{path}/accounts/{account}/entries", headers=owner), (200, []), "empty history")
    for account, customer in ((999, owner), (3, sender)):
        status, body = http(edge, "GET", f"{path}/accounts/{account}/balance", headers=customer)
        expect((status, body.get("code")), (404, "RESOURCE_NOT_FOUND"), "missing or foreign account")

    # 실제 원장 SELECT에 실패하도록 격리 DB의 앱 역할 권한만 잠시 제한한다.
    sql(INTERNAL, "REVOKE SELECT ON ledger FROM fink_ledger_app")
    try:
        status, body = http(core, "GET", "/internal/ledger/accounts/3/balance", headers=service)
        expect((status, body.get("code")), (500, "LEDGER_STORAGE_ERROR"), "core database read failure")
        status, body = http(edge, "GET", path + "/accounts/3/balance", headers=owner)
        expect((status, body.get("code")), (503, "RESULT_UNCONFIRMED"), "edge database read failure")
    finally:
        sql(INTERNAL, "GRANT SELECT ON ledger TO fink_ledger_app")

    withdrawal = dict(requestNo="RQ-NEW-W", accountId=3, requestType="출금", amount=1)
    status, body = http(edge, "POST", path, withdrawal, owner)
    expect((status, body.get("code")), (409, "INSUFFICIENT_FUNDS"), "zero balance withdrawal")
    expect(sql(INTERNAL, "SELECT count(*) FROM ledger WHERE account_id IN (3,4)"), "0", "no synthetic ledger rows")

    deposit = dict(requestNo="RQ-NEW-D", accountId=3, requestType="입금", amount=300,
                   depositReference="APPROVAL-FIRST")
    status, body = http(edge, "POST", path, deposit, owner)
    expect(status, 200, "approved first deposit")
    expect(http(edge, "POST", path, deposit, owner), (200, body), "same first deposit returns its original result")
    expect(sql(INTERNAL, "SELECT count(*), max(balance_after) FROM ledger WHERE account_id=3"),
           "1|300", "first deposit posts once")

    transfer = dict(requestNo="RQ-NEW-T", accountId=1, requestType="이체", amount=100, toAccountNo="110-4000")
    status, body = http(edge, "POST", path, transfer, sender)
    expect(status, 200, "transfer to a new account")
    expect(http(edge, "POST", path, transfer, sender), (200, body), "same transfer returns its original result")
    expect(sql(INTERNAL, "SELECT count(*), max(balance_after) FROM ledger WHERE account_id=4"),
           "1|100", "first transfer credit posts once")
    expect(sql(INTERNAL, "SELECT count(*) FROM ledger WHERE account_id=1 AND entry_type='이체출금' AND amount=100"),
           "1", "sender debited once")
    return checks


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--postman", action="store_true")
    run(parser.parse_args().postman)
