"""격리된 로컬 은행 환경(DB1·DB2, TLS Redis, 개발 인증서, 서버1·서버2)만 다루는 도구.

기존 PostgreSQL(5432)·여신 PostgreSQL(15432)·팀 DB·팀 Redis 에는 연결하지 않는다.
비밀값은 Windows DPAPI 로 묶은 .local/bank-runtime-auth.dpapi 와 자식 프로세스 환경변수에만 둔다.

    python local_bank.py initialize    새 클러스터(127.0.0.1:15433)에 DB1·DB2 만들기 (한 번만, 20~30분)
    python local_bank.py keys          은행 DB2와 여신 DB에 승인·인증·결과 서명 키 등록 (여신 DB를 새로 만들 때마다)
    python local_bank.py certificates  개발용 CA와 서비스 인증서 만들기 (있으면 그대로 둠)
    python local_bank.py redis         비밀번호와 TLS가 있는 원장 Redis 켜기 (Docker)
    python local_bank.py start|stop    은행 PostgreSQL 켜기·끄기
    python local_bank.py server2       서버2 실행 (https 18444)
    python local_bank.py server1       서버1 실행 (내부 https 18443, 브라우저 http 8080)
    python local_bank.py ai            FDS 등 서버3 작업 실행 (AI 작업 Redis 사용)
    python local_bank.py status        행 수와 연결 확인
"""
from __future__ import annotations

import base64
import json
import os
import re
import secrets
import socket
import subprocess
import sys
import time
from pathlib import Path

import psycopg
from psycopg import sql

import pg_runtime as credit
from pg_runtime import LOCAL, NO_WINDOW, PG_BIN, ROOT, dpapi, java_executable

REPO = ROOT.parent
RUNTIME = LOCAL / "bank-runtime"
DATA = RUNTIME / "pgdata"
STATE = RUNTIME / "state.json"
AUTH = LOCAL / "bank-runtime-auth.dpapi"
TLS = LOCAL / "fink-tls"
PORT = 15433
DB1 = "fink_service"
OWNER = "bank_owner"
REDIS_NAME = "fink-credit-local-redis"
REDIS_TLS_PORT = int(os.environ.get("FINK_LOCAL_REDIS_TLS_PORT", "16390"))
REDIS_AI_PORT = int(os.environ.get("FINK_LOCAL_REDIS_AI_PORT", "16391"))
KEYS = {"CREDIT_APPROVAL": "credit-local", "BANK_AUTH": "bank-auth-local", "BANK_RESULT": "bank-result-local"}


def auth(create: bool = False) -> dict[str, str]:
    if not AUTH.exists():
        if not create:
            raise RuntimeError("Run initialize first")
        key = lambda: base64.b64encode(secrets.token_bytes(48)).decode()
        values = {"owner_password": secrets.token_urlsafe(36), "bank1_db_password": secrets.token_urlsafe(36),
                  "bank2_db_password": secrets.token_urlsafe(36), "redis_password": secrets.token_urlsafe(36),
                  "ledger_payload_key": base64.b64encode(secrets.token_bytes(32)).decode(), "jwt_secret": key(),
                  "contact_key_base64": key(), "credit_approval_key_base64": key(),
                  "bank_auth_key_base64": key(), "bank_result_key_base64": key()}
        LOCAL.mkdir(exist_ok=True)
        with AUTH.open("xb") as stream:
            stream.write(dpapi(json.dumps(values).encode()))
    return json.loads(dpapi(AUTH.read_bytes(), decrypt=True))


def state() -> dict[str, str]:
    return json.loads(STATE.read_text(encoding="utf-8"))


def connect(database: str, user: str = OWNER, autocommit: bool = False):
    password = auth()[{OWNER: "owner_password", "fink_service_app": "bank1_db_password",
                       "fink_ledger_app": "bank2_db_password"}[user]]
    conn = psycopg.connect(host="127.0.0.1", port=PORT, dbname=database, user=user, password=password,
                           connect_timeout=3, autocommit=autocommit)
    directory = conn.execute("SELECT inet_server_port()").fetchone()[0]
    if directory != PORT:
        raise RuntimeError("Bank cluster identity mismatch")
    if not autocommit:
        conn.rollback()
    return conn


def pg_ctl(*arguments: str) -> None:
    with (RUNTIME / "control.log").open("ab") as output:
        result = subprocess.run([str(PG_BIN / "pg_ctl.exe"), "-D", str(DATA), *arguments], stdin=subprocess.DEVNULL,
                                stdout=output, stderr=subprocess.STDOUT, creationflags=NO_WINDOW, timeout=90)
    if result.returncode:
        raise RuntimeError("Bank PostgreSQL control failed; inspect control.log")


def start() -> None:
    running = subprocess.run([str(PG_BIN / "pg_ctl.exe"), "-D", str(DATA), "status"], stdout=subprocess.DEVNULL,
                             stderr=subprocess.DEVNULL, creationflags=NO_WINDOW).returncode == 0
    if not running:
        pg_ctl("-l", str(RUNTIME / "postgres.log"), "-w", "start")
    print("Bank PostgreSQL 127.0.0.1:15433 is running")


def stop() -> None:
    pg_ctl("-m", "fast", "-w", "stop")
    print("Stopped only the isolated bank cluster")


def run_script(database: str, path: Path, replace: dict[str, str] | None = None, settings: dict[str, str] | None = None) -> None:
    """원본 SQL 파일은 고치지 않는다. 바꿀 이름은 메모리에서만 바꿔 psql 표준 입력으로 보낸다."""
    text = path.read_text(encoding="utf-8")
    for old, new in (replace or {}).items():
        text = text.replace(old, new)
    prefix = "".join("SET {}={};\n".format(name, "'" + value.replace("'", "''") + "'") for name, value in (settings or {}).items())
    env = dict(os.environ, PGPASSWORD=auth()["owner_password"], PGCLIENTENCODING="UTF8")
    log = RUNTIME / (path.stem + ".log")
    began = time.time()
    with log.open("wb") as output:
        result = subprocess.run([str(PG_BIN / "psql.exe"), "-X", "-q", "-v", "ON_ERROR_STOP=1", "-h", "127.0.0.1", "-p", str(PORT),
                                 "-U", OWNER, "-d", database], input=(prefix + text).encode("utf-8"), stdout=output,
                                stderr=subprocess.STDOUT, env=env, creationflags=NO_WINDOW)
    if result.returncode:
        raise RuntimeError(f"{path.name} failed; inspect {log.name}")
    print(f"{path.name}: {time.time() - began:.0f}s", flush=True)


def initialize() -> None:
    if DATA.exists():
        raise RuntimeError("Isolated bank cluster already exists; refusing to initialize again")
    with socket.socket() as probe:
        probe.bind(("127.0.0.1", PORT))
    values = auth(create=True)
    RUNTIME.mkdir(parents=True, exist_ok=True)
    password_file = RUNTIME / "initdb.password"
    try:
        password_file.write_text(values["owner_password"], encoding="ascii")
        result = subprocess.run([str(PG_BIN / "initdb.exe"), "-D", str(DATA), "-U", OWNER, "--auth=scram-sha-256",
                                 "--encoding=UTF8", "--locale=C", "--pwfile=" + str(password_file)],
                                capture_output=True, creationflags=NO_WINDOW, timeout=180)
    finally:
        password_file.unlink(missing_ok=True)
    if result.returncode:
        raise RuntimeError("Bank initdb failed")
    with (DATA / "postgresql.conf").open("a", encoding="utf-8") as stream:
        stream.write("\nlisten_addresses='127.0.0.1'\nport=15433\nshared_buffers='512MB'\nwork_mem='64MB'\n"
                     "maintenance_work_mem='256MB'\nmax_wal_size='4GB'\nmax_connections=80\ntimezone='Asia/Seoul'\n"
                     "password_encryption='scram-sha-256'\nlog_statement='none'\nlog_min_error_statement='panic'\n")
    (DATA / "pg_hba.conf").write_text("host all all 127.0.0.1/32 scram-sha-256\nhost all all 0.0.0.0/0 reject\n"
                                      "host all all ::0/0 reject\n", encoding="utf-8")
    start()
    db2 = "fink_bank_isolated_" + secrets.token_hex(16)
    STATE.write_text(json.dumps({"db1": DB1, "db2": db2, "port": PORT}), encoding="utf-8")
    with connect("postgres", autocommit=True) as admin:
        for role, name in [("fink_service_app", "bank1_db_password"), ("fink_ledger_app", "bank2_db_password")]:
            admin.execute(sql.SQL("CREATE ROLE {} LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE PASSWORD {}")
                          .format(sql.Identifier(role), sql.Literal(values[name])))
        for database in [DB1, db2]:
            admin.execute(sql.SQL("CREATE DATABASE {}").format(sql.Identifier(database)))
    bank2, bank1 = REPO / "internal-server/src/main/resources/db", REPO / "external-server/src/main/resources/db"
    run_script(db2, bank2 / "init.sql", {"ON DATABASE fink_ledger ": f"ON DATABASE {db2} "})
    run_script(DB1, bank1 / "init2.sql", settings={
        "fink.source_conninfo": f"host=127.0.0.1 port={PORT} dbname={db2} user=fink_ledger_app password={values['bank2_db_password']}"})
    run_script(db2, bank2 / "ledger-transfer-write.sql")
    run_script(db2, bank2 / "credit-funding.sql")
    run_script(db2, bank2 / "credit-funding-recovery.sql")
    run_script(db2, bank2 / "credit-funding-draw-window.sql")
    run_script(DB1, bank1 / "transfer-write.sql")
    print("Initialized isolated bank databases")


def keys() -> None:
    values, db2 = auth(), state()["db2"]
    secret = {"CREDIT_APPROVAL": base64.b64decode(values["credit_approval_key_base64"]),
              "BANK_AUTH": base64.b64decode(values["bank_auth_key_base64"]),
              "BANK_RESULT": base64.b64decode(values["bank_result_key_base64"])}
    with connect(db2) as bank:
        for purpose, key_id in KEYS.items():
            bank.execute("INSERT INTO credit_bank_guard.signing_key(key_id,purpose,secret) VALUES(%s,%s,%s) ON CONFLICT DO NOTHING",
                         (key_id, purpose, secret[purpose]))
        used = bank.execute("SELECT coalesce(max(substr(request_no,3)::bigint),0) FROM public.credit_funding_authorization WHERE request_no ~ '^CF[0-9]{28}$'").fetchone()[0]
    with credit.connection("fink_credit_migrator") as c:
        # 여신 DB만 새로 만들면 요청 번호가 1부터 다시 시작해 은행에 남은 번호와 겹친다.
        c.execute("SELECT setval('credit.funding_request_number',%s) WHERE (SELECT last_value FROM credit.funding_request_number)<=%s AND %s>0", (used, used, used))
        c.execute("INSERT INTO credit_funding_guard.approval_key VALUES(%s,%s,true) ON CONFLICT DO NOTHING",
                  (KEYS["CREDIT_APPROVAL"], secret["CREDIT_APPROVAL"]))
        c.execute("INSERT INTO credit_funding_guard.bank_result_key VALUES(%s,%s) ON CONFLICT DO NOTHING",
                  (KEYS["BANK_RESULT"], secret["BANK_RESULT"]))
    print("Registered purpose-separated local keys")


def openssl_executable() -> str:
    for candidate in [os.environ.get("FINK_OPENSSL", ""), "C:/Program Files/Git/mingw64/bin/openssl.exe",
                      "C:/Program Files/Git/usr/bin/openssl.exe"]:
        if candidate and Path(candidate).is_file():
            return candidate
    raise RuntimeError("Set FINK_OPENSSL to an openssl executable")


def certificates() -> None:
    if (TLS / "ca.crt").exists():
        print("Development certificates already exist")
        return
    TLS.mkdir(parents=True)
    openssl = openssl_executable()

    def run(*arguments: str) -> None:
        subprocess.run([openssl, *arguments], cwd=TLS, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, check=True,
                       creationflags=NO_WINDOW)

    run("req", "-x509", "-newkey", "rsa:2048", "-nodes", "-keyout", "ca.key", "-out", "ca.crt", "-days", "90",
        "-subj", "/CN=fink-credit-local-ca", "-addext", "basicConstraints=critical,CA:TRUE",
        "-addext", "keyUsage=critical,keyCertSign,cRLSign")
    # 이름은 두 서버의 인증서 검사(CN)와 pg_runtime.py bridge 가 찾는 파일 이름을 그대로 따른다.
    for name, common_name, usage in [("server2", "localhost", "serverAuth"), ("platform-server", "localhost", "serverAuth"),
                                     ("credit-server", "localhost", "serverAuth"), ("redis", "localhost", "serverAuth"),
                                     ("server1", "external-server", "clientAuth"), ("credit-client", "fink-credit", "clientAuth")]:
        run("req", "-new", "-newkey", "rsa:2048", "-nodes", "-keyout", name + ".key", "-out", name + ".csr", "-subj", "/CN=" + common_name)
        (TLS / (name + ".ext")).write_text(
            "basicConstraints=critical,CA:FALSE\nkeyUsage=critical,digitalSignature,keyEncipherment\nextendedKeyUsage="
            + usage + "\nsubjectAltName=DNS:localhost,IP:127.0.0.1\n", encoding="ascii")
        run("x509", "-req", "-in", name + ".csr", "-CA", "ca.crt", "-CAkey", "ca.key", "-CAcreateserial",
            "-out", name + ".crt", "-days", "90", "-extfile", name + ".ext")
        (TLS / (name + ".csr")).unlink()
        (TLS / (name + ".ext")).unlink()
    print("Created development certificates under .local/fink-tls")


def redis() -> None:
    """원장 Redis는 TLS·비밀번호가 필수(TransferWriteConfiguration). 평문 포트는 이 PC의 AI 작업만 쓴다."""
    exists = subprocess.run(["docker", "inspect", REDIS_NAME], capture_output=True).returncode == 0
    if exists:
        subprocess.run(["docker", "start", REDIS_NAME], check=True, stdout=subprocess.DEVNULL)
    else:
        folder = RUNTIME / "redis"
        folder.mkdir(parents=True, exist_ok=True)
        for name in ["redis.crt", "redis.key", "ca.crt"]:
            (folder / name).write_bytes((TLS / name).read_bytes())
        (folder / "redis.conf").write_text(
            "port 6380\ntls-port 6379\ntls-cert-file /conf/redis.crt\ntls-key-file /conf/redis.key\n"
            "tls-ca-cert-file /conf/ca.crt\ntls-auth-clients no\nappendonly yes\nrequirepass "
            + auth()["redis_password"] + "\n", encoding="ascii")
        subprocess.run(["docker", "run", "-d", "--name", REDIS_NAME, "-p", f"127.0.0.1:{REDIS_TLS_PORT}:6379",
                        "-p", f"127.0.0.1:{REDIS_AI_PORT}:6380", "-v", str(folder) + ":/conf", "redis:7-alpine",
                        "redis-server", "/conf/redis.conf"], check=True, stdout=subprocess.DEVNULL)
    print(f"Ledger Redis TLS 127.0.0.1:{REDIS_TLS_PORT}, AI job Redis 127.0.0.1:{REDIS_AI_PORT}")


def base_environment() -> dict[str, str]:
    allowed = {"PATH", "SYSTEMROOT", "WINDIR", "TEMP", "TMP", "USERPROFILE", "APPDATA", "LOCALAPPDATA", "COMSPEC",
               "PATHEXT", "SYSTEMDRIVE", "HOMEDRIVE", "HOMEPATH", "PROGRAMFILES", "PROGRAMDATA"}
    env = {name: value for name, value in os.environ.items() if name.upper() in allowed}
    # 이 PC에 저장된 클라우드 자격 증명을 찾지 못하게 막는다.
    env.update(AWS_EC2_METADATA_DISABLED="true", AWS_SHARED_CREDENTIALS_FILE=str(LOCAL / "disabled-cloud-credentials"),
               AWS_CONFIG_FILE=str(LOCAL / "disabled-cloud-config"))
    return env


def bundle(name: str, certificate: str | None = None) -> dict[str, str]:
    prefix = "spring.ssl.bundle.pem." + name
    values = {prefix + ".truststore.certificate": (TLS / "ca.crt").as_uri()}
    if certificate:
        values[prefix + ".keystore.certificate"] = (TLS / (certificate + ".crt")).as_uri()
        values[prefix + ".keystore.private-key"] = (TLS / (certificate + ".key")).as_uri()
    return values


def properties(number: str) -> Path:
    """비밀값은 ${환경변수}로만 적는다. 이 파일이 있으면 팀 설정 파일은 읽지 않는다."""
    common = {
        "spring.datasource.driver-class-name": "org.postgresql.Driver", "spring.sql.init.mode": "never",
        "spring.jpa.open-in-view": "false", "server.address": "127.0.0.1", "server.ssl.enabled": "true",
        "server.ssl.client-auth": "need", "spring.data.redis.host": "localhost",
        "spring.data.redis.port": str(REDIS_TLS_PORT), "spring.data.redis.password": "${FINK_BANK_REDIS_PASSWORD}",
        "spring.data.redis.ssl.enabled": "true", "spring.data.redis.ssl.bundle": "ledger-redis",
        "spring.data.redis.timeout": "10s", "fink.ledger.payload-key": "${FINK_LOCAL_LEDGER_PAYLOAD_KEY}",
        "fink.ledger.transfer-mtls.enabled": "true", **bundle("ledger-redis"),
    }
    if number == "2":
        values = {**common, "server.port": "18444", "spring.application.name": "internal-server",
                  "spring.datasource.url": f"jdbc:postgresql://127.0.0.1:{PORT}/{state()['db2']}",
                  "spring.datasource.username": "fink_ledger_app", "spring.datasource.password": "${FINK_BANK2_DB_PASSWORD}",
                  "spring.jpa.hibernate.ddl-auto": "validate", "spring.data.redis.repositories.enabled": "false",
                  "server.ssl.bundle": "bank-local", **bundle("bank-local", "server2"), "queue.worker-count": "4",
                  "fink.ledger.store.enabled": "true", "fink.ledger.write.enabled": "true",
                  "fink.ledger.account-auth.enabled": "true", "fink.ledger.deposit.educational.enabled": "true",
                  "fink.ledger.credit.enabled": "true", "fink.ledger.credit.auth-key-id": KEYS["BANK_AUTH"],
                  "fink.ledger.credit.auth-key-base64": "${FINK_LOCAL_BANK_AUTH_KEY}"}
    else:
        values = {**common, "server.port": "18443", "spring.application.name": "external-server",
                  "spring.datasource.url": f"jdbc:postgresql://127.0.0.1:{PORT}/{DB1}",
                  "spring.datasource.username": "fink_service_app", "spring.datasource.password": "${FINK_BANK1_DB_PASSWORD}",
                  "spring.jpa.hibernate.ddl-auto": "none", "spring.data.redis.lettuce.pool.max-active": "32",
                  "spring.data.redis.lettuce.pool.max-wait": "2s",
                  "server.ssl.bundle": "platform-local", **bundle("platform-local", "platform-server"), **bundle("internal", "server1"),
                  "server.forward-headers-strategy": "none", "credit.local-http.enabled": "true",
                  "internal.url": "https://127.0.0.1:18444", "jwt.secret": "${FINK_LOCAL_JWT_SECRET}",
                  "jwt.access-token-time": "60m", "jwt.cookie-secure": "false",
                  "spring.http.clients.connect-timeout": "3s", "spring.http.clients.read-timeout": "10s",
                  "spring.servlet.multipart.max-file-size": "5MB", "spring.servlet.multipart.max-request-size": "6MB",
                  "spring.servlet.multipart.file-size-threshold": "6MB",
                  # 일반 거래: 준비 확인을 마친 격리 환경에서만 켠다.
                  "fink.transfer.write.enabled": "true", "fink.transfer.write.prerequisites-verified": "true",
                  "fink.fds.demo-policy.enabled": "true", "ai.jobs.redis.url": "${FINK_LOCAL_AI_REDIS_URL}",
                  "fink.ledger.copy-sync.enabled": "false",
                  # 여신 연동
                  "credit.identity.enabled": "true", "credit.identity.url": "https://127.0.0.1:18080",
                  "credit.funding.enabled": "true", "credit.platform.contact-key-base64": "${FINK_LOCAL_CONTACT_KEY}",
                  # 바깥으로 나가는 기능은 모두 끈다.
                  "sms.enabled": os.environ.get("FINK_LOCAL_SMS_ENABLED", "false"),
                  "credit.platform.sms-enabled": os.environ.get("FINK_LOCAL_SMS_ENABLED", "false"),
                  "sms.api-key": "local-disabled", "sms.api-secret": "local-disabled", "sms.from": "00000000000",
                  "google.vision.api-key": "local-disabled", "market.ecos.api-key": "", "market.krx.api-key": "",
                  "market.telegram.enabled": "false", "market.gemini.api-key": "",
                  "face.check-on": "false", "idcard.copy-on": "false", "idcard.bucket": "",
                  "pc.check-on": os.environ.get("FINK_LOCAL_PC_CHECK", "true")}
    path = LOCAL / f"bank{number}.local.properties"
    path.write_text("".join(f"{name}={value}\n" for name, value in values.items()), encoding="utf-8")
    return path


def server(number: str) -> None:
    values = auth()
    env = base_environment()
    env.update({f"FINK_BANK{number}_DB_PASSWORD": values[f"bank{number}_db_password"],
                "FINK_BANK_REDIS_PASSWORD": values["redis_password"], "FINK_LOCAL_LEDGER_PAYLOAD_KEY": values["ledger_payload_key"]})
    if number == "1":
        env.update(FINK_LOCAL_JWT_SECRET=values["jwt_secret"], FINK_LOCAL_CONTACT_KEY=values["contact_key_base64"],
                   FINK_LOCAL_AI_REDIS_URL=f"redis://:{values['redis_password']}@127.0.0.1:{REDIS_AI_PORT}/0")
    else:
        env.update(FINK_LOCAL_BANK_AUTH_KEY=values["bank_auth_key_base64"])
    service = "external-server" if number == "1" else "internal-server"
    location = "--spring.config.location=" + properties(number).as_uri()
    jar = REPO / service / "build/libs" / (service + "-0.0.1.jar")
    launcher = os.environ.get(f"FINK_BANK{number}_LAUNCHER")  # 시험용 대체 실행 인자(@파일). 없으면 원본 jar 를 쓴다.
    command = [str(java_executable()), "-Dfile.encoding=UTF-8", "-Dstdout.encoding=UTF-8", "-Duser.timezone=Asia/Seoul",
               *(["@" + launcher] if launcher else ["-jar", str(jar)]), location]
    with (LOCAL / f"bank{number}.log").open("ab") as log:
        process = subprocess.Popen(command, cwd=REPO, env=env, stdin=subprocess.DEVNULL, stdout=log, stderr=log, creationflags=NO_WINDOW)
        try:
            process.wait()
        finally:
            if process.poll() is None:
                process.terminate()
                process.wait(timeout=20)
    raise SystemExit(process.returncode)


def server1() -> None:
    server("1")


def server2() -> None:
    server("2")


def ai() -> None:
    """FDS 판정(ai-server/job_worker.py)을 격리된 AI 작업 Redis에만 연결해 실행한다."""
    python = Path(os.environ.get("FINK_AI_PYTHON", REPO / "ai-server/.venv/Scripts/python.exe"))
    if not python.is_file():
        raise RuntimeError("Set FINK_AI_PYTHON to a Python with ai-server/requirements.txt installed")
    env = base_environment()
    env.update(AI_JOBS_REDIS_URL=f"redis://:{auth()['redis_password']}@127.0.0.1:{REDIS_AI_PORT}/0", PYTHONUTF8="1",
               GEMINI_API_KEY="", FDS_SHADOW_ENABLED="false")
    raise SystemExit(subprocess.call([str(python), "-u", "job_worker.py"], cwd=REPO / "ai-server", env=env))


def status() -> None:
    current = state()
    with connect(current["db2"]) as bank2, connect(DB1) as bank1:
        count = lambda conn, table: conn.execute("SELECT count(*) FROM " + table).fetchone()[0]
        print(json.dumps({"db2": {t: count(bank2, t) for t in ["member", "account", "ledger", "credit_account_lifecycle", "credit_funding_result"]},
                          "db1": {t: count(bank1, t) for t in ["account", "ledger", "transfer", "employee", "credential"]}}))


if __name__ == "__main__":
    commands = {name: globals()[name] for name in ["initialize", "keys", "certificates", "redis", "start", "stop",
                                                   "server1", "server2", "ai", "status"]}
    if len(sys.argv) != 2 or sys.argv[1] not in commands:
        raise SystemExit(__doc__)
    try:
        commands[sys.argv[1]]()
    except (RuntimeError, psycopg.Error, subprocess.SubprocessError) as error:
        message = str(error) if isinstance(error, RuntimeError) else type(error).__name__
        raise SystemExit("LOCAL_BANK_FAILED " + message) from None
