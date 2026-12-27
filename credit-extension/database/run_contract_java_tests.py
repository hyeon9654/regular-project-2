"""Opt-in Java/PostgreSQL tests with DPAPI credentials only in the child environment."""
import os
import subprocess

from pg_runtime import ROOT, LOCAL, credentials, connection, NO_WINDOW


def main():
    with connection("credit_owner") as conn:
        assert conn.execute("SELECT version FROM credit.flyway_schema_history WHERE version='003' AND success").fetchone()
    values = credentials()
    env = dict(os.environ, JAVA_HOME="C:/Program Files/Eclipse Adoptium/jdk-17.0.20.101-hotspot",
               CREDIT_PG_TESTS="true", CREDIT_DB_URL="jdbc:postgresql://127.0.0.1:15432/fink_credit_dev",
               CREDIT_DB_PASSWORD=values["fink_credit_app"], CREDIT_INFRASTRUCTURE_ENABLED="false",
               CREDIT_TEST_OWNER_PASSWORD=values["credit_owner"],
               CREDIT_DB_ENABLED="false", CREDIT_REDIS_ENABLED="false", CREDIT_MIGRATIONS_ENABLED="false")
    result = subprocess.run([str(ROOT / "credit-api/gradlew.bat"), "--gradle-user-home", str(ROOT / ".cache/gradle"),
                             "--project-dir", str(ROOT / "credit-api"), "--no-daemon", "--offline", "test", "bootJar", "--rerun-tasks"],
                            env=env, capture_output=True, creationflags=NO_WINDOW, timeout=180)
    output = (result.stdout + result.stderr).decode("utf-8", errors="replace")
    for value in values.values():
        output = output.replace(value, "[REDACTED]")
    (LOCAL / "phase03-java-tests.log").write_text(output, encoding="utf-8")
    print("CREDIT_JAVA_PG_TESTS", "PASS" if result.returncode == 0 else "FAIL", "(sanitized local report)")
    raise SystemExit(result.returncode)


if __name__ == "__main__":
    main()
