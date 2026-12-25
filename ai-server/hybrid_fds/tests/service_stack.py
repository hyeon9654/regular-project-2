"""Run the real servers on disposable data: PostgreSQL, Redis, server 2, server 1 and `python start.py`.

Everything listens on loopback with random ports and lives in a temporary folder. It never reads a
developer's .env, application.properties, database or Redis. All customers are fictitious.
"""
import base64
import contextlib
import hashlib
import hmac
import json
import os
import re
import secrets
import signal
import socket
import ssl
import subprocess
import sys
import tempfile
import threading
import time
from http.client import HTTPConnection
from pathlib import Path

import redis

ROOT = Path(__file__).resolve().parents[3]
AI = ROOT / "ai-server"
PG = Path(os.environ.get("PG_BIN", r"C:\Program Files\PostgreSQL\17\bin"))
REDIS_EXE = os.environ.get("FDS_SHADOW_TEST_REDIS_EXE", "")
HOST, DB1, DB2 = "127.0.0.1", "shadow_test_db1", "shadow_test_db2"
EXE = ".exe" if os.name == "nt" else ""
HIDDEN = {"creationflags": subprocess.CREATE_NO_WINDOW} if os.name == "nt" else {}
RECIPIENT = "110-2000"


def free_port():
    with socket.socket() as sock:
        sock.bind((HOST, 0))
        return sock.getsockname()[1]


def wait_for(check, seconds, message):
    end = time.monotonic() + seconds
    while time.monotonic() < end:
        value = check()
        if value:
            return value
        time.sleep(0.1)
    raise AssertionError(message)


def listening(port):
    try:
        with socket.create_connection((HOST, port), timeout=0.2):
            return True
    except OSError:
        return False


class TlsFront:
    """Server 1 accepts the ledger Redis over TLS only. The test Redis has no TLS, so this ends it."""

    def __init__(self, certificate, key, target):
        context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
        context.load_cert_chain(certificate, key)
        self.context, self.target = context, target
        self.server = socket.create_server((HOST, 0))
        self.port = self.server.getsockname()[1]
        threading.Thread(target=self.accept, daemon=True).start()

    def accept(self):
        while True:
            try:
                client, _ = self.server.accept()
            except OSError:
                return
            threading.Thread(target=self.serve, args=(client,), daemon=True).start()

    def serve(self, client):
        # A memory BIO keeps one thread per direction safe on the same TLS session.
        incoming, outgoing, lock = ssl.MemoryBIO(), ssl.MemoryBIO(), threading.Lock()
        tls = self.context.wrap_bio(incoming, outgoing, server_side=True)
        upstream = socket.create_connection((HOST, self.target))
        for sock in (client, upstream):
            sock.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)

        def flush():
            data = outgoing.read()
            if data:
                client.sendall(data)

        def back():
            with contextlib.suppress(OSError, ssl.SSLError):
                while data := upstream.recv(65536):
                    with lock:
                        tls.write(data)
                        flush()
            for sock in (client, upstream):
                with contextlib.suppress(OSError):
                    sock.shutdown(socket.SHUT_RDWR)

        started = False
        with contextlib.suppress(OSError, ssl.SSLError):
            while data := client.recv(65536):
                plain = b""
                with lock:
                    incoming.write(data)
                    try:
                        if not started:
                            tls.do_handshake()
                            started = True
                            threading.Thread(target=back, daemon=True).start()
                        while part := tls.read(65536):
                            plain += part
                    except ssl.SSLWantReadError:
                        pass
                    flush()
                if plain:
                    upstream.sendall(plain)
        for sock in (client, upstream):
            sock.close()


class OldRedisFront:
    """Server 2 needs Redis 6.2 for XPENDING ... IDLE. On an older test server the option is left out.

    The XCLAIM that follows checks the same idle time again, so the ledger queue behaves the same.
    """
    IDLE = re.compile(rb"\*(\d+)\r\n(\$8\r\nXPENDING\r\n(?:\$\d+\r\n[^\r]*\r\n){2})\$4\r\nIDLE\r\n\$\d+\r\n\d+\r\n")

    def __init__(self, target):
        self.target, self.server = target, socket.create_server((HOST, 0))
        self.port = self.server.getsockname()[1]
        threading.Thread(target=self.accept, daemon=True).start()

    def accept(self):
        while True:
            try:
                client, _ = self.server.accept()
            except OSError:
                return
            upstream = socket.create_connection((HOST, self.target))
            for pair in ((client, upstream, True), (upstream, client, False)):
                threading.Thread(target=self.copy, args=pair, daemon=True).start()

    def copy(self, source, target, rewrite):
        source.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
        with contextlib.suppress(OSError):
            while data := source.recv(65536):
                if rewrite:
                    data = self.IDLE.sub(lambda m: b"*%d\r\n" % (int(m[1]) - 2) + m[2], data)
                target.sendall(data)
        for sock in (source, target):
            with contextlib.suppress(OSError):
                sock.shutdown(socket.SHUT_RDWR)


class Redis:
    def __init__(self, folder, name, maxmemory=None):
        self.folder, self.name, self.maxmemory = folder, name, maxmemory
        self.port, self.password = free_port(), secrets.token_urlsafe(24)
        self.url = f"redis://:{self.password}@{HOST}:{self.port}/0"
        self.client = redis.Redis(host=HOST, port=self.port, password=self.password, decode_responses=True,
                                  socket_timeout=5)
        self.process = None
        self.start()

    def start(self):
        config = self.folder / f"{self.name}.conf"
        limit = f"maxmemory {self.maxmemory}\nmaxmemory-policy noeviction\n" if self.maxmemory else ""
        config.write_text(f"bind {HOST}\nport {self.port}\nrequirepass {self.password}\nsave \"\"\n"
                          f"appendonly no\n{limit}", encoding="ascii")
        self.process = subprocess.Popen([REDIS_EXE, config.name], cwd=self.folder, stdout=subprocess.DEVNULL,
                                        stderr=subprocess.DEVNULL, **HIDDEN)
        wait_for(self.alive, 10, "test Redis did not start")

    def alive(self):
        try:
            return self.client.ping()
        except redis.RedisError:
            return False

    def stop(self):
        if self.process.poll() is None:
            self.process.terminate()
            self.process.wait(10)


class Stack:
    def __init__(self, folder):
        self.folder, self.closers = Path(folder), []
        self.key = secrets.token_bytes(32)
        self.payload_key = base64.b64encode(secrets.token_bytes(32)).decode()
        self.admin_password, self.app_password = secrets.token_urlsafe(24), secrets.token_urlsafe(24)
        self.edge = self.core = self.ai = None
        self.starts = 0

    # ----- infrastructure -----
    def prepare(self):
        certs = self.folder / "certs"
        subprocess.run(["powershell.exe", "-NoProfile", "-ExecutionPolicy", "RemoteSigned", "-File",
                        str(ROOT / "scripts/make-dev-certs.ps1"), "-CertDir", str(certs), "-Days", "1"],
                       check=True, capture_output=True, timeout=60)
        self.certs = certs
        self.start_database()
        self.redis = Redis(self.folder, "ai-redis")
        self.closers.append(self.redis.stop)
        self.ledger_redis = Redis(self.folder, "ledger-redis")
        self.closers.append(self.ledger_redis.stop)
        self.tls = TlsFront(certs / "server2.crt", certs / "server2.key", self.ledger_redis.port)
        self.closers.append(self.tls.server.close)
        self.core_redis_port = self.ledger_redis.port
        banner = subprocess.run([REDIS_EXE, "--version"], capture_output=True, text=True, **HIDDEN).stdout
        version = re.search(r"v=(\d+)\.(\d+)", banner)
        if (int(version[1]), int(version[2])) < (6, 2):
            front = OldRedisFront(self.ledger_redis.port)
            self.closers.append(front.server.close)
            self.core_redis_port = front.port

    def start_database(self):
        self.pg_port, cluster = free_port(), self.folder / "pgdata"
        self.pg_env = dict(os.environ, PGPASSWORD=self.admin_password, PGCLIENTENCODING="UTF8")
        password = self.folder / "pw"
        password.write_text(self.admin_password, encoding="ascii")

        def pg(name, *arguments):
            with (self.folder / "pg.log").open("ab") as log:
                subprocess.run([str(PG / (name + EXE)), *map(str, arguments)], env=self.pg_env, check=True,
                               stdout=log, stderr=log, timeout=90)

        pg("initdb", "-D", cluster, "-U", "shadow_admin", "-A", "scram-sha-256", "--encoding=UTF8",
           "--locale=C", "--pwfile", password)
        password.unlink()
        pg("pg_ctl", "-D", cluster, "-l", self.folder / "postgres.log", "-o",
           f"-h {HOST} -p {self.pg_port} -c max_connections=60 -c shared_preload_libraries=pg_stat_statements",
           "-w", "start")
        self.closers.append(lambda: pg("pg_ctl", "-D", cluster, "-m", "immediate", "-w", "stop"))
        for role in ("fink_ledger_app", "fink_service_app"):
            self.sql("postgres", f"CREATE ROLE {role} LOGIN PASSWORD '{self.app_password}'")
        self.sql("postgres", f"CREATE DATABASE {DB1}")
        self.sql("postgres", f"CREATE DATABASE {DB2}")
        self.sql(DB1, "CREATE EXTENSION pg_stat_statements")
        internal = ROOT / "internal-server/src/main/resources/db"
        external = ROOT / "external-server/src/main/resources/db"
        self.sql(DB2, "CREATE EXTENSION pgcrypto;" + definitions(internal / "init.sql"))
        self.sql(DB2, (internal / "ledger-transfer-write.sql").read_text("utf8"))
        self.sql(DB1, definitions(external / "init2.sql"))
        self.sql(DB1, (external / "transfer-write.sql").read_text("utf8"))

    def sql(self, database, text):
        done = subprocess.run([str(PG / ("psql" + EXE)), "-X", "-qAt", "-w", "-v", "ON_ERROR_STOP=1", "-h", HOST,
                               "-p", str(self.pg_port), "-U", "shadow_admin", "-d", database],
                              input=text, env=self.pg_env, capture_output=True, encoding="utf8", **HIDDEN)
        if done.returncode:
            raise RuntimeError(done.stderr.replace(self.app_password, "***")[-800:])
        return done.stdout.strip()

    def history_reads(self):
        """How often the customer history was read, how long that took and how many rows it returned."""
        calls, spent, rows = self.sql(DB1, """SELECT coalesce(sum(calls), 0), round(coalesce(sum(total_exec_time), 0)::numeric, 1),
            coalesce(sum(rows), 0) FROM pg_stat_statements WHERE query LIKE '%a.member_id = $1 AND t.request_id <> $2%'
            AND query NOT LIKE '%pg_stat_statements%'""").split("|")
        return int(calls), float(spent), int(rows)

    # ----- servers -----
    def server(self, name, module, properties, environment, java=()):
        # An older server 1 can be measured with the same data and load.
        other = os.environ.get("FINK_TEST_EDGE_JAR") if name == "server1" else None
        jar = Path(other) if other else next(
            p for p in (ROOT / module / "build/libs").glob("*.jar") if "plain" not in p.name)
        # The committed example is the configuration. Only addresses and switches are added here.
        config = self.folder / f"{name}.properties"
        config.write_text((ROOT / module / "src/main/resources/application.properties.example").read_text("utf8"),
                          encoding="utf8")
        clean = {k: v for k, v in os.environ.items()
                 if not k.startswith(("FINK_", "SPRING_", "PG", "JWT_", "SMS_", "FDS_", "AI_"))}
        # One file per start: on Windows two processes would overwrite each other's lines in a shared one.
        self.starts += 1
        log = (self.folder / f"{name}.{self.starts:03}.log").open("ab")
        process = subprocess.Popen(
            [str(Path(os.environ["JAVA_HOME"]) / f"bin/java{EXE}"), "-Dfile.encoding=UTF-8", *java, "-jar", str(jar),
             f"--spring.config.location={config.as_uri()}", f"--server.address={HOST}",
             "--logging.file.name=", "--spring.jpa.hibernate.ddl-auto=none", *properties],
            cwd=self.folder, env={**clean, "SPRING_DATASOURCE_PASSWORD": self.app_password, **environment},
            stdout=log, stderr=subprocess.STDOUT, **HIDDEN)
        log.close()
        self.closers.append(lambda: stop_process(process))
        return process

    def bundle(self, name, certificate):
        return [f"--spring.ssl.bundle.pem.{name}.{key}={(self.certs / file).as_uri()}" for key, file in (
            ("keystore.certificate", certificate + ".crt"), ("keystore.private-key", certificate + ".key"),
            ("truststore.certificate", "ca.crt"))]

    def database(self, name, user):
        return [f"--spring.datasource.url=jdbc:postgresql://{HOST}:{self.pg_port}/{name}",
                f"--spring.datasource.username={user}"]

    def start_core(self):
        self.core_port = free_port()
        self.core = self.server("server2", "internal-server", [
            f"--server.port={self.core_port}", "--server.ssl.bundle=server2", "--server.ssl.client-auth=need",
            *self.bundle("server2", "server2"), *self.database(DB2, "fink_ledger_app"),
            f"--spring.data.redis.host={HOST}", f"--spring.data.redis.port={self.core_redis_port}",
            f"--spring.data.redis.password={self.ledger_redis.password}",
            "--fink.ledger.store.enabled=true", "--fink.ledger.write.enabled=true",
            "--fink.ledger.account-auth.enabled=true", "--fink.ledger.transfer-mtls.enabled=true",
        ], {"FINK_LEDGER_PAYLOAD_KEY": self.payload_key})
        return self.core

    def start_edge(self, shadow=None, shadow_url="", demo=True, zone="Asia/Seoul", properties=()):
        """Server 1 with the shadow switched by the environment variable only, as in a real setup."""
        if self.edge and self.edge.poll() is None:
            stop_process(self.edge)
        self.edge_port = free_port()
        environment = {"FINK_LEDGER_PAYLOAD_KEY": self.payload_key, "AI_JOBS_REDIS_URL": self.redis.url}
        if shadow is not None:
            environment["FDS_SHADOW_ENABLED"] = "true" if shadow else "false"
        if shadow_url:
            environment["FDS_SHADOW_REDIS_URL"] = shadow_url
        self.edge = self.server("server1", "external-server", [
            f"--server.port={self.edge_port}", *self.database(DB1, "fink_service_app"),
            "--spring.data.redis.host=localhost", f"--spring.data.redis.port={self.tls.port}",
            f"--spring.data.redis.password={self.ledger_redis.password}", "--spring.data.redis.ssl.enabled=true",
            "--spring.data.redis.ssl.bundle=internal", *self.bundle("internal", "server1"),
            f"--jwt.secret={base64.b64encode(self.key).decode()}",
            "--sms.api-key=fixture", "--sms.api-secret=fixture", "--sms.from=000",
            f"--internal.url=https://localhost:{self.core_port}", "--fink.ledger.transfer-mtls.enabled=true",
            "--fink.transfer.write.enabled=true", "--fink.transfer.write.prerequisites-verified=true",
            f"--fink.fds.demo-policy.enabled={str(demo).lower()}", "--face.check-on=false",
            "--idcard.copy-on=false", "--pc.check-on=false", *properties,
        ], environment, java=[f"-Duser.timezone={zone}"])
        return self.edge

    def wait_server(self, process, port, name):
        def ready():
            if process.poll() is not None:
                raise AssertionError(f"{name} ended during startup\n" + self.log(name)[-2500:])
            return listening(port)
        wait_for(ready, 90, f"{name} did not start")

    def start_ai(self, shadow=False, shadow_url="", wait=True, **more):
        """Exactly the documented command: python start.py"""
        self.ai_port = free_port()
        clean = {k: v for k, v in os.environ.items()
                 if not k.startswith(("AI_", "FDS_", "MARKET_", "LANGSMITH_", "EXPLANATION_", "GEMINI_"))}
        environment = {**clean, "AI_PORT": str(self.ai_port), "AI_JOBS_REDIS_URL": self.redis.url,
                       "FDS_SHADOW_ENABLED": "true" if shadow else "false", "PYTHONUTF8": "1",
                       "PYTHONDONTWRITEBYTECODE": "1", **more}
        if shadow_url:
            environment["FDS_SHADOW_REDIS_URL"] = shadow_url
        log = (self.folder / "ai.log").open("ab")
        options = {"creationflags": subprocess.CREATE_NEW_PROCESS_GROUP} if os.name == "nt" else {}
        self.ai = subprocess.Popen([sys.executable, "start.py"], cwd=AI, env=environment, stdout=log,
                                   stderr=subprocess.STDOUT, **options)
        log.close()
        self.closers.append(self.stop_ai)
        if wait:
            wait_for(lambda: listening(self.ai_port), 30, "start.py did not listen")
            wait_for(lambda: self.redis.client.exists("ai:worker:heartbeat"), 40, "job_worker did not start")
        return self.ai

    def stop_ai(self):
        """The same signal as Ctrl+C or a service stop."""
        if self.ai and self.ai.poll() is None:
            self.ai.send_signal(signal.CTRL_BREAK_EVENT if os.name == "nt" else signal.SIGTERM)
            try:
                self.ai.wait(40)
            except subprocess.TimeoutExpired:
                stop_process(self.ai)
                raise AssertionError("start.py did not stop")

    def log(self, name):
        return "".join(path.read_text("utf8", errors="replace") for path in
                       [*sorted(self.folder.glob(f"{name}.*.log")), self.folder / f"{name}.log"] if path.exists())

    # ----- requests -----
    def token(self, member):
        def encode(value):
            return base64.urlsafe_b64encode(json.dumps(value).encode()).rstrip(b"=")
        now = int(time.time())
        data = encode({"alg": "HS256", "typ": "JWT"}) + b"." + encode(
            {"sub": str(member), "role": "CUSTOMER", "iat": now, "exp": now + 1800})
        return (data + b"." + base64.urlsafe_b64encode(hmac.digest(self.key, data, hashlib.sha256)).rstrip(b"=")).decode()

    def post(self, path, body, member):
        connection = HTTPConnection(HOST, self.edge_port, timeout=20)
        try:
            connection.request("POST", path, json.dumps(body).encode(),
                               {"Content-Type": "application/json", "Authorization": "Bearer " + self.token(member)})
            response = connection.getresponse()
            return response.status, json.loads(response.read() or b"{}")
        finally:
            connection.close()

    def transfer(self, number, member, account, amount, to=RECIPIENT, preflight=False):
        body = {"requestNo": number, "accountId": account, "requestType": "이체", "amount": amount, "toAccountNo": to}
        if preflight:
            return self.post("/api/customer/transfers/preflight", body, member)
        return self.post("/api/customer/transfers", {**body, "accountPassword": "1234"}, member)

    def close(self):
        for closer in reversed(self.closers):
            with contextlib.suppress(Exception):
                closer()


def stop_process(process):
    if process.poll() is None:
        process.terminate()
        process.wait(20)


def definitions(path):
    """Tables, indexes and grants of the real schema file, without its sample rows."""
    wanted = ("CREATE TABLE public.", "CREATE TABLE market.", "CREATE TABLE IF NOT EXISTS", "CREATE SCHEMA",
              "CREATE INDEX", "CREATE UNIQUE INDEX", "GRANT", "ALTER TABLE")
    found, current = [], None
    with path.open(encoding="utf8") as source:
        for line in source:
            if current is None and line.startswith(wanted) and " ON seed_" not in line and "UNIQUE INDEX ON" not in line:
                current = []
            if current is not None:
                current.append(line)
                if line.split("--")[0].rstrip().endswith(";"):
                    found.append("".join(current))
                    current = None
    return "\n".join(found)


@contextlib.contextmanager
def stack():
    if not Path(REDIS_EXE).is_file():
        raise SystemExit("FDS_SHADOW_TEST_REDIS_EXE must name a local redis-server executable")
    with tempfile.TemporaryDirectory(prefix="fink-shadow-", ignore_cleanup_errors=True) as folder:
        running = Stack(folder)
        try:
            running.prepare()
            yield running
        except AssertionError:
            for name in ("server2", "server1", "ai"):
                lines = [x for x in running.log(name).splitlines() if re.search("WARN|ERROR|Exception|worker", x) and "TCP_KEEP" not in x
                         and "\tat " not in x]
                print(f"--- {name}", *lines[-12:], sep="\n", flush=True)
            raise
        finally:
            running.close()
