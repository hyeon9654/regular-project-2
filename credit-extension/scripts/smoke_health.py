"""Start only the new HTTP skeletons, inspect their health, and stop our own PIDs.

No database, Redis, migration, worker or existing application is started.
"""

import json
import os
from pathlib import Path
import subprocess
import time
import urllib.error
import urllib.request

ROOT = Path(__file__).resolve().parents[1]
LOCAL = ROOT / ".local"
OPENER = urllib.request.build_opener(urllib.request.ProxyHandler({}))


def response(url: str) -> tuple[int, dict]:
    try:
        result = OPENER.open(url, timeout=0.5)
    except urllib.error.HTTPError as exc:
        result = exc
    with result:
        return result.status, json.load(result)


def run() -> None:
    LOCAL.mkdir(exist_ok=True)
    (LOCAL / "tmp").mkdir(exist_ok=True)
    processes: list[subprocess.Popen] = []
    handles = []
    java_candidates = sorted(Path("C:/Program Files/Eclipse Adoptium").glob("jdk-17*/bin/java.exe"))
    java_executable = os.getenv("CREDIT_JAVA_EXECUTABLE") or (str(java_candidates[-1]) if java_candidates else None)
    if not java_executable:
        raise RuntimeError("Installed Java 17 is required for the credit smoke check")
    try:
        flags = subprocess.CREATE_NO_WINDOW if os.name == "nt" else 0
        java_log = (LOCAL / "java-smoke.log").open("w", encoding="utf-8")
        ai_log = (LOCAL / "python-smoke.log").open("w", encoding="utf-8")
        handles.extend([java_log, ai_log])
        java = subprocess.Popen([
            java_executable, f"-Djava.io.tmpdir={LOCAL / 'tmp'}", "-jar",
            str(ROOT / "credit-api/build/libs/credit-api-0.0.1-SNAPSHOT.jar"),
            "--server.address=127.0.0.1", "--server.port=18080",
            "--credit.infrastructure-enabled=false", "--credit.migrations.enabled=false",
            "--spring.flyway.enabled=false"], cwd=ROOT, stdout=java_log,
            stderr=subprocess.STDOUT, creationflags=flags)
        processes.append(java)
        ai_env = dict(os.environ, CREDIT_AI_WORKERS_AUTOSTART="false", CREDIT_AI_PORT="18000")
        ai = subprocess.Popen([str(ROOT / "credit-ai/.venv/Scripts/python.exe"), "-m", "credit_ai"],
            cwd=ROOT / "credit-ai", env=ai_env, stdout=ai_log,
            stderr=subprocess.STDOUT, creationflags=flags)
        processes.append(ai)
        for port, process in [(18080, java), (18000, ai)]:
            deadline = time.monotonic() + 30
            while True:
                if process.poll() is not None:
                    raise RuntimeError(f"New service {port} exited; inspect its local smoke log")
                try:
                    status, body = response(f"http://127.0.0.1:{port}/health")
                    assert status == 200 and body["status"] == "UP"
                    print(f"New service {port}: HTTP 200 UP")
                    break
                except (OSError, urllib.error.URLError):
                    if time.monotonic() >= deadline:
                        raise RuntimeError(f"New service {port} did not become healthy") from None
                    time.sleep(0.2)
        status, body = response("http://127.0.0.1:18080/health/ready")
        assert status == 503 and body["status"] == "NOT_CONFIGURED"
        print("Credit readiness: HTTP 503 NOT_CONFIGURED (no DB/Redis connection)")
    finally:
        for process in reversed(processes):
            if process.poll() is None:
                process.terminate()
                try:
                    process.wait(timeout=5)
                except subprocess.TimeoutExpired:
                    process.kill()
                    process.wait(timeout=5)
        for handle in handles:
            handle.close()
        print("Stopped only the smoke check's own child processes")


if __name__ == "__main__":
    run()
