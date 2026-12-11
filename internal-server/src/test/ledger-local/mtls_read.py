"""임시 인증서로 운영 원장 조회 클라이언트와 팀 X.509 필터를 검증한다."""
import json
import os
import shutil
import ssl
import subprocess
import time
from http.client import HTTPSConnection
from pathlib import Path


def make_certs(directory):
    directory.mkdir()
    openssl = os.environ.get("OPENSSL_BIN") or shutil.which("openssl") or r"C:\Program Files\Git\usr\bin\openssl.exe"

    def run(*args):
        result = subprocess.run([openssl, *args], cwd=directory, capture_output=True)
        if result.returncode:
            raise RuntimeError(f"Temporary TLS certificate generation failed at openssl {args[0]}")

    def ca(name):
        run("req", "-x509", "-newkey", "rsa:2048", "-nodes", "-days", "1", "-subj", f"/CN={name}",
            "-addext", "basicConstraints=critical,CA:TRUE", "-addext", "keyUsage=critical,keyCertSign,cRLSign",
            "-keyout", name + ".key", "-out", name + ".crt")

    def sign(name, subject, issuer, purpose, extra=""):
        run("req", "-new", "-newkey", "rsa:2048", "-nodes", "-subj", f"/CN={subject}",
            "-keyout", name + ".key", "-out", name + ".csr")
        settings = name + ".ext"
        (directory / settings).write_text(
            "basicConstraints=critical,CA:FALSE\nkeyUsage=critical,digitalSignature,keyEncipherment\n"
            f"extendedKeyUsage={purpose}\n{extra}", encoding="ascii")
        run("x509", "-req", "-in", name + ".csr", "-CA", issuer + ".crt", "-CAkey", issuer + ".key",
            "-CAcreateserial", "-days", "1", "-extfile", settings, "-out", name + ".crt")

    ca("test-ca")
    ca("other-ca")
    sign("core", "localhost", "test-ca", "serverAuth", "subjectAltName=DNS:localhost\n")
    sign("edge", "external-server", "test-ca", "clientAuth")
    sign("wrong-name", "unknown-server", "test-ca", "clientAuth")
    sign("wrong-ca", "external-server", "other-ca", "clientAuth")


def bundle(directory, name, certificate):
    prefix = f"--spring.ssl.bundle.pem.{name}"
    return (
        f"{prefix}.keystore.certificate={(directory / (certificate + '.crt')).as_uri()}",
        f"{prefix}.keystore.private-key={(directory / (certificate + '.key')).as_uri()}",
        f"{prefix}.truststore.certificate={(directory / 'test-ca.crt').as_uri()}",
    )


def core_request(directory, port, path, member=None, cert="edge", auth=None, body=None):
    tls = ssl.create_default_context(cafile=directory / "test-ca.crt")
    if cert is not None:
        tls.load_cert_chain(directory / (cert + ".crt"), directory / (cert + ".key"))
    # 인증서 누락과 CA 불일치의 TLS 경고를 핸드셰이크 단계에서 확인한다.
    tls.maximum_version = ssl.TLSVersion.TLSv1_2
    headers = {"Content-Type": "application/json"}
    if member is not None and not isinstance(member, tuple):
        headers["X-Fink-Member"] = member
    if auth is not None:
        headers["Authorization"] = auth
    conn = HTTPSConnection("localhost", port, context=tls, timeout=12)
    try:
        data = json.dumps(body, ensure_ascii=False).encode() if body is not None else None
        if isinstance(member, tuple):
            conn.putrequest("GET", path)
            for value in member:
                conn.putheader("X-Fink-Member", value)
            conn.endheaders()
        else:
            conn.request("POST" if data else "GET", path, data, headers)
        version = conn.sock.version()
        response = conn.getresponse()
        raw = response.read()
        parsed = json.loads(raw) if raw and "application/json" in response.getheader("Content-Type", "") else {}
        return response.status, parsed, version
    finally:
        conn.close()


def exercise_mtls(temp, sql, internal, external, free_port, start_core, start_edge, customer, http, identities=None):
    directory = temp / "mtls"
    make_certs(directory)
    empty = int(sql(internal, """
        INSERT INTO account(member_id, account_no, password_hash, created_at)
        VALUES (7, '110-9900', 'fixture', CURRENT_TIMESTAMP) RETURNING account_id;
        """))
    core_port = free_port()
    stop_core = start_core(core_port, ("--server.ssl.bundle=server2", "--server.ssl.client-auth=need",
                           *bundle(directory, "server2", "core")))
    edge_port = free_port()
    edge_properties = ("--fink.ledger.client.enabled=true", "--fink.ledger.client.journal-enabled=true",
                       *bundle(directory, "internal", "edge"))
    stop_edge = start_edge(edge_port, (*edge_properties, f"--internal.url=https://localhost:{core_port}"))
    edge_path = "/api/customer/transfers"
    core_path = "/internal/ledger"
    balance_path = core_path + "/accounts/1/balance"
    checks = 0

    def expect(actual, expected, description):
        nonlocal checks
        if actual != expected:
            raise AssertionError(f"{description}: expected {expected!r}, got {actual!r}")
        checks += 1
        print(f"mTLS PASS {description}", flush=True)

    def edge_get(path, headers=customer):
        return http(edge_port, "GET", edge_path + path, headers=headers)

    def core_get(path=balance_path, **kwargs):
        return core_request(directory, core_port, path, **kwargs)

    def rejects_handshake(description, **kwargs):
        try:
            core_get(member="7", **kwargs)
        except ssl.SSLError:
            expect(True, True, description)
        else:
            raise AssertionError(f"{description}: the request reached HTTP")

    balance = int(sql(internal, "SELECT balance_after FROM ledger WHERE account_id=1 ORDER BY entry_id DESC LIMIT 1"))
    status, body, version = core_get(member="7")
    expect((status, body.get("balanceAfter"), version), (200, balance, "TLSv1.2"), "trusted client TLS handshake")
    status, body = edge_get("/accounts/1/balance")
    expect((status, body.get("accountId"), body.get("balanceAfter")), (200, 1, balance), "edge owned balance")
    status, rows = edge_get("/accounts/1/entries?size=2")
    expect((status, [row.get("accountId") for row in rows]), (200, [1, 1]), "edge owned ledger history")
    status, body = edge_get(f"/accounts/{empty}/balance")
    expect((status, body.get("accountId"), body.get("balanceAfter"), body.get("txNo")),
           (200, empty, 0, None), "empty DB2 account balance without DB1 projection")
    expect(edge_get(f"/accounts/{empty}/entries"), (200, []), "empty DB2 ledger history")

    rejects_handshake("member header without client certificate", cert=None)
    rejects_handshake("client certificate from untrusted CA", cert="wrong-ca")
    rejects_handshake("Basic alone cannot authenticate", cert=None, auth="Basic dGVzdDp0ZXN0")
    expect(core_get(member="7", cert="wrong-name")[0], 403, "trusted CA but unauthorized client CN")
    for header, description in (
        (None, "missing member header"), ("not-a-member", "malformed member header"),
        (("7", "7"), "duplicate member header"), ("7,8", "comma-separated member IDs"),
        ("0", "zero member ID"), ("-7", "negative member ID"), ("9223372036854775808", "member ID overflow"),
    ):
        status, body, _ = core_get(member=header)
        expect((status, body.get("code")), (403, "UNTRUSTED_CALLER"), description)
    status, body, _ = core_get(member="7", auth="Basic dGVzdDp0ZXN0")
    expect((status, body.get("code")), (403, "UNTRUSTED_CALLER"), "TLS verifier receives no Basic from edge")
    status, body = edge_get("/accounts/2/balance", {**customer, "X-Fink-Member": "8"})
    expect((status, body.get("code")), (404, "RESOURCE_NOT_FOUND"), "customer cannot spoof a different owner")
    status, body, _ = core_get(core_path + "/accounts/2/entries", member="7")
    expect((status, body.get("code")), (404, "NOT_FOUND"), "core checks history ownership")

    request = dict(requestNo="RQ-MTLS-BLOCKED", accountId=1, requestType="출금", amount=1)
    status, body = http(edge_port, "POST", edge_path, request, customer)
    expect((status, body.get("code")), (503, "TRANSFER_STORE_NOT_READY"), "edge writes remain disabled")
    status, body, _ = core_request(directory, core_port, core_path + "/transfers", member="7", body=request)
    expect((status, body.get("code")), (503, "LEDGER_NOT_READY"), "core writes remain disabled")
    status, body, _ = core_get(core_path + "/accounts/1/requests/RQ-W", member="7")
    expect((status, body.get("code")), (503, "LEDGER_NOT_READY"), "request number lookup still requires request store")
    expect(sql(external, "SELECT count(*) FROM transfer WHERE request_no='RQ-MTLS-BLOCKED'"),
           "0", "edge write guard created no receipt")
    expect(sql(internal, "SELECT count(*) FROM ledger_request_link WHERE request_no='RQ-MTLS-BLOCKED'"),
           "0", "core write guard created no link")

    redirect = "/accounts/9900001/balance"
    expect(core_get(core_path + redirect + "?followed=1", member="7")[0], 200, "redirect target is reachable")
    status, body = edge_get(redirect)
    expect((status, body.get("code")), (503, "RESULT_UNCONFIRMED"), "redirect is neither followed nor accepted")
    before = time.monotonic()
    status, body = edge_get("/accounts/9900002/balance")
    elapsed = time.monotonic() - before
    expect((status, body.get("code")), (503, "RESULT_UNCONFIRMED"), "slow mTLS response is rejected")
    expect(4.5 <= elapsed < 8.5, True, f"5-second response timeout measured at {elapsed:.2f}s")
    stop_edge()

    wrong_host_port = free_port()
    start_edge(wrong_host_port, (*edge_properties, f"--internal.url=https://127.0.0.1:{core_port}"))
    status, body = http(wrong_host_port, "GET", edge_path + "/accounts/1/balance", headers=customer)
    expect((status, body.get("code")), (503, "RESULT_UNCONFIRMED"), "Java rejects server certificate hostname mismatch")
    status, body = http(wrong_host_port, "GET", "/api/customer/accounts", headers=customer)
    expect((status, body.get("code")), (503, "LEDGER_DOWN"), "account list rejects wrong server hostname")
    from account_read_check import exercise_accounts
    read_port = free_port()
    stop_read = start_edge(read_port, (*edge_properties, f"--internal.url=https://localhost:{core_port}"))
    checks += exercise_accounts(directory, read_port, core_port, customer, identities, http,
                                sql, internal, external, stop_core)
    stop_read()
    return checks
