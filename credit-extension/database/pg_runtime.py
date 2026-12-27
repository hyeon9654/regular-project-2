"""Manage only the approved local credit PostgreSQL cluster (never existing DBs).

Secrets stay in memory or Windows DPAPI ciphertext. initdb receives its password
through a local named pipe, not a command argument or plaintext password file.
"""
from __future__ import annotations

import ctypes
from ctypes import wintypes
import json
import os
from pathlib import Path
import secrets
import shutil
import socket
import subprocess
import sys
import threading
import uuid

import psycopg
from psycopg import sql

ROOT = Path(__file__).resolve().parents[1]
DATA = ROOT / "database/runtime/pg18"
LOCAL = ROOT / ".local"
SECRET_FILE = LOCAL / "credit-postgres.dpapi"
if os.environ.get("FINK_PG_BIN"):
    PG_BIN = Path(os.environ["FINK_PG_BIN"])
elif shutil.which("pg_ctl"):
    PG_BIN = Path(shutil.which("pg_ctl")).parent
else:
    PG_BIN = Path(os.environ.get("ProgramFiles", "C:/Program Files")) / "PostgreSQL/18/bin"
PORT = 15432
DB = "fink_credit_dev"
NO_WINDOW = subprocess.CREATE_NO_WINDOW if os.name == "nt" else 0


class Blob(ctypes.Structure):
    _fields_ = [("size", wintypes.DWORD), ("data", ctypes.POINTER(ctypes.c_ubyte))]


def java_executable() -> Path:
    if os.environ.get("JAVA_HOME"):
        executable = Path(os.environ["JAVA_HOME"]) / "bin/java.exe"
    elif shutil.which("java"):
        executable = Path(shutil.which("java"))
    else:
        raise RuntimeError("Set JAVA_HOME to the project JDK before starting credit services")
    if not executable.is_file():
        raise RuntimeError("Configured Java executable is missing")
    return executable


def dpapi(data: bytes, decrypt: bool = False) -> bytes:
    buffer = ctypes.create_string_buffer(data)
    source = Blob(len(data), ctypes.cast(buffer, ctypes.POINTER(ctypes.c_ubyte)))
    target = Blob()
    api = ctypes.windll.crypt32.CryptUnprotectData if decrypt else ctypes.windll.crypt32.CryptProtectData
    if not api(ctypes.byref(source), None, None, None, None, 1, ctypes.byref(target)):
        raise RuntimeError("DPAPI operation failed")
    try:
        return ctypes.string_at(target.data, target.size)
    finally:
        ctypes.windll.kernel32.LocalFree(target.data)


def credentials(create: bool = False) -> dict[str, str]:
    LOCAL.mkdir(exist_ok=True)
    if not SECRET_FILE.exists():
        if not create:
            raise RuntimeError("Credit credentials have not been provisioned")
        values = {role: secrets.token_urlsafe(36) for role in
                  ["credit_owner", "fink_credit_migrator", "fink_credit_app"]}
        with SECRET_FILE.open("xb") as stream:
            stream.write(dpapi(json.dumps(values).encode()))
    return json.loads(dpapi(SECRET_FILE.read_bytes(), decrypt=True))


def paths_safe() -> None:
    if not DATA.resolve().is_relative_to(ROOT.resolve()):
        raise RuntimeError("Credit data directory escaped the extension")
    for path in [DATA, *DATA.parents]:
        if path == ROOT.parent:
            break
        if path.is_symlink() or (hasattr(os.path, "isjunction") and os.path.isjunction(path)):
            raise RuntimeError("Linked data directories are not accepted")
    if DATA.resolve() == Path("C:/Program Files/PostgreSQL/18/data").resolve():
        raise RuntimeError("Existing PostgreSQL data directory rejected")


def own_running_cluster() -> None:
    paths_safe()
    lines = (DATA / "postmaster.pid").read_text(encoding="utf-8").splitlines()
    if Path(lines[1]).resolve() != DATA.resolve() or int(lines[3]) != PORT:
        raise RuntimeError("Cluster identity or port mismatch")


def connection(role: str = "fink_credit_app", database: str = DB, *, autocommit: bool = False):
    own_running_cluster()
    if role not in {"credit_owner", "fink_credit_migrator", "fink_credit_app"}:
        raise RuntimeError("Unapproved credit role")
    if database not in {DB, "postgres"} or (database == "postgres" and role != "credit_owner"):
        raise RuntimeError("Unapproved credit database")
    conn = psycopg.connect(host="127.0.0.1", port=PORT, dbname=database, user=role,
                           password=credentials()[role], connect_timeout=3,
                           application_name="credit-extension-setup", autocommit=autocommit)
    try:
        identity = conn.execute("SELECT current_database(),current_user,host(inet_server_addr()),inet_server_port()").fetchone()
        if identity != (database, role, "127.0.0.1", PORT):
            raise RuntimeError("Credit PostgreSQL connection identity mismatch")
        if database == DB:
            marker = conn.execute("SELECT project_code FROM credit_guard.environment_marker WHERE singleton").fetchone()
            if marker != ("credit-extension-dev-v1",):
                raise RuntimeError("Credit PostgreSQL marker mismatch")
        # Leave a clean transaction so isolation levels can still be selected by tests.
        if not autocommit:
            conn.rollback()
        return conn
    except Exception:
        conn.close()
        raise RuntimeError("Credit PostgreSQL identity verification failed") from None


def run_pg(arguments: list[str]) -> None:
    # PostgreSQL is long-lived: do not let an inherited capture pipe keep communicate() waiting.
    with (LOCAL / "postgres-control.log").open("ab") as output:
        result = subprocess.run(arguments, stdin=subprocess.DEVNULL, stdout=output,
                                stderr=subprocess.STDOUT, creationflags=NO_WINDOW, timeout=40)
    # Standard tool output contains no password. Never expose raw failures or connection details.
    if result.returncode:
        raise RuntimeError(f"Credit PostgreSQL tool failed: {Path(arguments[0]).name}, code={result.returncode}")


def initialize() -> None:
    paths_safe()
    if DATA.exists() and any(DATA.iterdir()):
        raise RuntimeError("Refusing to overwrite a nonempty cluster directory")
    with socket.socket() as probe:
        probe.bind(("127.0.0.1", PORT))
    values = credentials(create=True)
    DATA.parent.mkdir(parents=True, exist_ok=True)
    kernel = ctypes.WinDLL("kernel32", use_last_error=True)
    kernel.CreateNamedPipeW.restype = wintypes.HANDLE
    kernel.CreateNamedPipeW.argtypes = [wintypes.LPCWSTR, wintypes.DWORD, wintypes.DWORD,
                                      wintypes.DWORD, wintypes.DWORD, wintypes.DWORD,
                                      wintypes.DWORD, ctypes.c_void_p]
    kernel.ConnectNamedPipe.argtypes = [wintypes.HANDLE, ctypes.c_void_p]
    kernel.WriteFile.argtypes = [wintypes.HANDLE, ctypes.c_void_p, wintypes.DWORD,
                                ctypes.POINTER(wintypes.DWORD), ctypes.c_void_p]
    for name in ["FlushFileBuffers", "DisconnectNamedPipe", "CloseHandle"]:
        getattr(kernel, name).argtypes = [wintypes.HANDLE]
    pipe_name = "\\\\.\\pipe\\fink-credit-initdb-" + uuid.uuid4().hex
    handle = kernel.CreateNamedPipeW(pipe_name, 2, 0, 1, 4096, 4096, 0, None)
    if handle == wintypes.HANDLE(-1).value:
        raise RuntimeError("Unable to create private password pipe")
    failures = []

    def supply_password():
        try:
            if not kernel.ConnectNamedPipe(handle, None) and ctypes.get_last_error() != 535:
                raise RuntimeError("Password pipe connection failed")
            raw = (values["credit_owner"] + "\n").encode()
            written = wintypes.DWORD()
            if not kernel.WriteFile(handle, raw, len(raw), ctypes.byref(written), None):
                raise RuntimeError("Password pipe write failed")
            kernel.FlushFileBuffers(handle)
        except Exception:
            failures.append("Password pipe failed")
        finally:
            kernel.DisconnectNamedPipe(handle)
            kernel.CloseHandle(handle)

    writer = threading.Thread(target=supply_password, daemon=True)
    writer.start()
    result = subprocess.run([str(PG_BIN / "initdb.exe"), "-D", str(DATA), "-U", "credit_owner",
                             "--auth=scram-sha-256", "--encoding=UTF8", "--locale=C",
                             "--pwfile=" + pipe_name], capture_output=True, creationflags=NO_WINDOW, timeout=90)
    writer.join(timeout=3)
    if result.returncode or failures:
        raise RuntimeError("New credit initdb failed; password and tool output withheld")
    with (DATA / "postgresql.conf").open("a", encoding="utf-8") as stream:
        stream.write("\n# Approved credit-extension instance only\nlisten_addresses='127.0.0.1'\nport=15432\n"
                     "shared_buffers='64MB'\nmax_connections=30\ntimezone='Asia/Seoul'\n"
                     "password_encryption='scram-sha-256'\nlog_statement='none'\n"
                     "log_min_error_statement='panic'\nlog_min_messages='warning'\n")
    (DATA / "pg_hba.conf").write_text(
        "host fink_credit_dev fink_credit_app 127.0.0.1/32 scram-sha-256\n"
        "host fink_credit_dev fink_credit_migrator 127.0.0.1/32 scram-sha-256\n"
        "host fink_credit_dev credit_owner 127.0.0.1/32 scram-sha-256\n"
        "host postgres credit_owner 127.0.0.1/32 scram-sha-256\n"
        "host all all 0.0.0.0/0 reject\nhost all all ::0/0 reject\n", encoding="utf-8")
    print("Initialized dedicated PostgreSQL cluster; secrets protected with DPAPI")


def start() -> None:
    paths_safe()
    if (DATA / "postmaster.pid").exists():
        own_running_cluster()
        status_result = subprocess.run([str(PG_BIN / "pg_ctl.exe"), "-D", str(DATA), "status"],
                                       stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
                                       creationflags=NO_WINDOW, timeout=5)
        if status_result.returncode == 0:
            print("Dedicated credit cluster is already running")
            return
        if status_result.returncode != 3:
            raise RuntimeError("Credit cluster status is inconclusive; refusing startup")
        # A previous stop/crash can leave a PID file. PostgreSQL, not this helper,
        # checks and removes stale files during its normal startup procedure.
    run_pg([str(PG_BIN / "pg_ctl.exe"), "-D", str(DATA), "-l", str(LOCAL / "postgres-server.log"),
            "-o", "-h 127.0.0.1 -p 15432", "-w", "-t", "30", "start"])
    own_running_cluster()
    print("Started only dedicated PostgreSQL at 127.0.0.1:15432")


def provision() -> None:
    values = credentials()
    with connection("credit_owner", "postgres", autocommit=True) as admin:
        if admin.execute("SELECT 1 FROM pg_database WHERE datname=%s", (DB,)).fetchone():
            raise RuntimeError("Credit database already exists; refusing bootstrap replay")
        for role in ["fink_credit_migrator", "fink_credit_app"]:
            admin.execute(sql.SQL("CREATE ROLE {} LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION PASSWORD {}")
                          .format(sql.Identifier(role), sql.Literal(values[role])))
        admin.execute("CREATE DATABASE fink_credit_dev OWNER fink_credit_migrator")
    # The database was just created above, so its marker does not exist yet.
    # Bootstrap is deliberately separate from the normal marker-verified connection path.
    with psycopg.connect(host="127.0.0.1", port=PORT, dbname=DB, user="credit_owner",
                         password=values["credit_owner"], autocommit=True, connect_timeout=3) as admin:
        admin.execute("REVOKE ALL ON DATABASE fink_credit_dev FROM PUBLIC")
        admin.execute("GRANT CONNECT ON DATABASE fink_credit_dev TO fink_credit_app, fink_credit_migrator")
        admin.execute("REVOKE CREATE ON SCHEMA public FROM PUBLIC")
        admin.execute("CREATE SCHEMA credit AUTHORIZATION fink_credit_migrator")
        admin.execute("CREATE SCHEMA credit_guard AUTHORIZATION credit_owner")
        admin.execute("CREATE TABLE credit_guard.environment_marker (singleton boolean PRIMARY KEY DEFAULT true CHECK(singleton), project_code text NOT NULL CHECK(project_code='credit-extension-dev-v1'))")
        admin.execute("INSERT INTO credit_guard.environment_marker VALUES(true,'credit-extension-dev-v1')")
        admin.execute("GRANT USAGE ON SCHEMA credit_guard TO fink_credit_migrator, fink_credit_app")
        admin.execute("GRANT SELECT ON credit_guard.environment_marker TO fink_credit_migrator, fink_credit_app")
        admin.execute("GRANT USAGE ON SCHEMA credit TO fink_credit_app")
        admin.execute("ALTER DEFAULT PRIVILEGES FOR ROLE fink_credit_migrator IN SCHEMA credit GRANT SELECT, INSERT, UPDATE ON TABLES TO fink_credit_app")
    print("Created fink_credit_dev, dedicated roles, schemas and protected marker")


def status() -> None:
    with connection("credit_owner") as conn:
        data = conn.execute("SELECT current_database(), host(inet_server_addr()), inet_server_port(), current_setting('data_directory'), current_setting('server_version')").fetchone()
        if data[0] != DB or data[1] != "127.0.0.1" or data[2] != PORT or Path(data[3]).resolve() != DATA.resolve():
            raise RuntimeError("Credit PostgreSQL identity mismatch")
        print(json.dumps(dict(zip(["database", "bind", "port", "data_directory", "server_version"], data)), ensure_ascii=False))


def migrate() -> None:
    own_running_cluster()
    values = credentials()
    env = dict(os.environ, CREDIT_DB_PORT=str(PORT),
               CREDIT_DB_URL="jdbc:postgresql://127.0.0.1:15432/fink_credit_dev",
               CREDIT_MIGRATIONS_ENABLED="true", CREDIT_MIGRATION_APPROVAL="CREDIT_DEV_MIGRATION_APPROVED",
               CREDIT_MIGRATION_PASSWORD=values["fink_credit_migrator"],
               CREDIT_INFRASTRUCTURE_ENABLED="false", CREDIT_DB_ENABLED="false", CREDIT_REDIS_ENABLED="false")
    java = java_executable()
    result = subprocess.run([str(java), "-jar", str(ROOT / "credit-api/build/libs/credit-api-0.0.1-SNAPSHOT.jar"),
                             "--spring.main.web-application-type=none"], env=env, capture_output=True,
                            creationflags=NO_WINDOW, timeout=60)
    output = (result.stdout + result.stderr).decode("utf-8", errors="replace")
    for secret in values.values():
        output = output.replace(secret, "[REDACTED]")
    (LOCAL / "flyway-execution.log").write_text(output, encoding="utf-8")
    if result.returncode:
        raise RuntimeError("Credit Flyway failed; inspect sanitized local execution log")
    with connection("credit_owner") as conn:
        rows = conn.execute("SELECT version, description, success FROM credit.flyway_schema_history WHERE version IS NOT NULL ORDER BY installed_rank").fetchall()
    print("FLYWAY_HISTORY", json.dumps(rows))


def bridge() -> None:
    """Run only the authenticated credit API; never create demo members or observe test eligibility."""
    from analysis_demo import environment
    from demo import safe_local
    own_running_cluster()
    with connection("credit_owner") as conn:
        if conn.execute("SELECT count(*),max(version::integer) FROM credit.flyway_schema_history WHERE success AND version IS NOT NULL").fetchone() != (31,31):
            raise RuntimeError("Approved V031 is required")
    tls=LOCAL/"fink-tls"
    for filename in ["credit-server.crt","credit-server.key","credit-client.crt","credit-client.key","ca.crt"]:
        if not (tls/filename).is_file(): raise RuntimeError("Local credit certificates are missing")
    cap=os.environ.get("FINK_CREDIT_RECOMMENDATION_CAP")
    rate=os.environ.get("FINK_CREDIT_RECOMMENDATION_RATE")
    if not cap or not rate: raise RuntimeError("Explicit educational recommendation settings required")
    secret_file=LOCAL/"fink-bridge-otp.dpapi"
    safe_local(secret_file)
    if not secret_file.exists(): secret_file.write_bytes(dpapi(secrets.token_urlsafe(48).encode()))
    env={k:v for k,v in environment().items() if not k.startswith(("CREDIT_DEMO_","CREDIT_LOCAL_DEMO_"))}
    env.update(CREDIT_INFRASTRUCTURE_ENABLED="true",CREDIT_DB_ENABLED="true",CREDIT_DB_PORT="15432",
        CREDIT_DB_URL="jdbc:postgresql://127.0.0.1:15432/fink_credit_dev",CREDIT_DB_PASSWORD=credentials()["fink_credit_app"],
        CREDIT_MIGRATIONS_ENABLED="false",CREDIT_REDIS_ENABLED="false",CREDIT_BRIDGE_OTP_PEPPER=dpapi(secret_file.read_bytes(),decrypt=True).decode())
    java=java_executable()
    args=[str(java),"-jar",str(ROOT/"credit-api/build/libs/credit-api-0.0.1-SNAPSHOT.jar"),"--spring.profiles.active=fink-bridge",
        "--server.address=127.0.0.1","--server.port=18080","--server.ssl.enabled=true","--server.ssl.client-auth=need","--server.ssl.bundle=credit-local",
        "--credit.bridge.enabled=true","--credit.bridge.approval-enabled=true","--credit.bridge.recommendation-cap="+cap,"--credit.bridge.recommendation-rate="+rate,
        "--credit.funding.enabled=true","--credit.platform.enabled=true","--credit.platform.url=https://127.0.0.1:18443",
        "--credit.funding.worker-enabled="+os.environ.get("CREDIT_FINK_WORKER_ENABLED","false"),
        "--credit.platform.sms-enabled="+os.environ.get("FINK_CREDIT_SMS_ENABLED","false")]
    for field,file in [("keystore.certificate","credit-server.crt"),("keystore.private-key","credit-server.key"),("truststore.certificate","ca.crt")]:
        args.append("--spring.ssl.bundle.pem.credit-local."+field+"="+(tls/file).as_uri())
    for field,file in [("keystore.certificate","credit-client.crt"),("keystore.private-key","credit-client.key"),("truststore.certificate","ca.crt")]:
        args.append("--spring.ssl.bundle.pem.credit-platform-client."+field+"="+(tls/file).as_uri())
    with (LOCAL/"credit-bridge.log").open("ab") as log:
        process=subprocess.Popen(args,cwd=ROOT/"credit-api",env=env,stdout=log,stderr=log,creationflags=NO_WINDOW)
        try: process.wait()
        finally:
            if process.poll() is None: process.terminate();process.wait(timeout=15)

if __name__ == "__main__":
    try:
        command = sys.argv[1]
        if command not in {"initialize", "start", "provision", "status", "stop", "migrate", "bridge"}:
            raise RuntimeError("Unknown credit command")
        if command == "stop":
            own_running_cluster()
            run_pg([str(PG_BIN / "pg_ctl.exe"), "-D", str(DATA), "-m", "fast", "-w", "stop"])
            print("Stopped only dedicated credit cluster")
        else:
            globals()[command]()
    except Exception as exc:
        print("CREDIT_SETUP_FAILED", type(exc).__name__, "(details withheld; no secrets printed)")
        raise SystemExit(1) from None
