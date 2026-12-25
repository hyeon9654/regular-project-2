"""Check only the new Java HTTP service with the new DB, without enabling Redis."""
import json
import os
import subprocess
import sys
import time

from pg_runtime import credentials, ROOT, LOCAL, own_running_cluster

sys.path.insert(0, str(ROOT / "scripts"))
from smoke_health import response, OPENER


def main():
    own_running_cluster()
    env = dict(os.environ, CREDIT_INFRASTRUCTURE_ENABLED="true", CREDIT_DB_ENABLED="true",
               CREDIT_REDIS_ENABLED="false", CREDIT_MIGRATIONS_ENABLED="false",
               CREDIT_DB_URL="jdbc:postgresql://127.0.0.1:15432/fink_credit_dev", CREDIT_DB_PORT="15432",
               CREDIT_DB_PASSWORD=credentials()["fink_credit_app"])
    with (LOCAL / "java-db-health.log").open("w", encoding="utf-8") as log:
        process = subprocess.Popen(["C:/Program Files/Eclipse Adoptium/jdk-17.0.20.101-hotspot/bin/java.exe",
            "-jar", str(ROOT / "credit-api/build/libs/credit-api-0.0.1-SNAPSHOT.jar"),
            "--server.address=127.0.0.1", "--server.port=18080"], env=env, cwd=ROOT,
            stdout=log, stderr=subprocess.STDOUT, creationflags=subprocess.CREATE_NO_WINDOW)
        try:
            deadline = time.monotonic() + 25
            while True:
                if process.poll() is not None:
                    raise RuntimeError("New Java DB health process exited")
                try:
                    status, body = response("http://127.0.0.1:18080/health")
                    assert status == 200 and body["status"] == "UP"
                    break
                except OSError:
                    if time.monotonic() >= deadline:
                        raise RuntimeError("New Java DB health timed out") from None
                    time.sleep(0.1)
            status, body = response("http://127.0.0.1:18080/health/ready")
            assert status == 503 and body == {"status": "NOT_CONFIGURED", "database": "UP", "redis": "NOT_CONFIGURED"}
            print("NEW_DB_HTTP_READINESS", status, json.dumps(body, sort_keys=True))
            status, body = response("http://127.0.0.1:18080/api/customer/credit/contracts")
            assert status == 401 and set(body) == {"code", "message"} and body["code"] == "UNAUTHORIZED"
            print("FINK_ERROR_CONTRACT HTTP 401 {code,message}: PASS")
        finally:
            process.terminate()
            process.wait(timeout=8)
            print("Stopped only the new Java DB-health process")


if __name__ == "__main__":
    main()
