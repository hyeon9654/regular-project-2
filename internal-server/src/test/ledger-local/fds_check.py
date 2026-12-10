"""원장과 접수 DB를 격리한 상태로 운영 FDS HTTP 클라이언트를 검증한다."""
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
import threading
import time


def exercise_fds(sql, internal, external, free_port, start_edge, customer, call_core, http, core_posts):
    path = "/api/customer/transfers"
    received = []
    checks = 0

    def expect(actual, expected, label):
        nonlocal checks
        if actual != expected:
            raise AssertionError(f"{label}: expected {expected!r}, got {actual!r}")
        checks += 1

    def receipt(number):
        return sql(external, f"""
            SELECT t.status, t.result_tx_no IS NULL, t.processed_at IS NULL, i.rejection IS NULL
            FROM transfer t JOIN transfer_intent i USING (request_no) WHERE t.request_no='{number}'
            """)

    def snapshot():
        return sql(internal, """
            SELECT (SELECT count(*) FROM ledger), (SELECT count(*) FROM ledger_request_link),
                   (SELECT balance_after FROM ledger WHERE account_id=1 ORDER BY entry_id DESC LIMIT 1)
            """)

    class PredictionFixture(BaseHTTPRequestHandler):
        def request_body(self):
            if self.headers.get("Transfer-Encoding", "").lower() != "chunked":
                return self.rfile.read(int(self.headers["Content-Length"]))
            chunks = []
            while True:
                size = int(self.rfile.readline().split(b";", 1)[0].strip(), 16)
                if size == 0:
                    self.rfile.readline()
                    return b"".join(chunks)
                chunks.append(self.rfile.read(size))
                self.rfile.read(2)

        def do_POST(self):
            payload = json.loads(self.request_body())
            number = payload["requestNo"]
            received.append((self.path, payload, receipt(number), self.headers.get("Authorization"),
                             self.headers.get("X-Fink-Member")))
            if number == "RQ-FDS-TIMEOUT":
                time.sleep(6.5)
            response = dict(requestNo=number, status="not_evaluated", riskScore=None)
            if number == "RQ-FDS-MISMATCH":
                response["requestNo"] = "RQ-OTHER"
            if number == "RQ-FDS-UNKNOWN":
                response["status"] = "unknown_status"
            if number == "RQ-FDS-NOSCORE":
                response.pop("riskScore")
            if number == "RQ-FDS-SCORE":
                response["riskScore"] = 0
            raw = b"{" if number == "RQ-FDS-INVALID" else json.dumps(response).encode()
            self.send_response(200)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(raw)))
            self.end_headers()
            try:
                self.wfile.write(raw)
            except (BrokenPipeError, ConnectionResetError, ConnectionAbortedError):
                # 응답 제한 검사에서는 먼저 연결을 닫은 서버1에 더 이상 응답할 수 없다.
                if number != "RQ-FDS-TIMEOUT":
                    raise

        def log_message(self, *_):
            pass

    def post(number, amount=100000):
        return http(edge, "POST", path, dict(requestNo=number, accountId=1,
                                            requestType="출금", amount=amount), customer)

    pending = "처리중|t|t|t"
    with ThreadingHTTPServer(("127.0.0.1", 0), PredictionFixture) as ai:
        threading.Thread(target=ai.serve_forever, daemon=True).start()
        try:
            edge = free_port()
            start_edge(edge, ai.server_port)
            before = snapshot()
            base_posts = len(core_posts)
            for suffix, code in (
                ("HOLD", "FDS_PENDING"), ("MISMATCH", "FDS_UNAVAILABLE"), ("UNKNOWN", "FDS_UNAVAILABLE"),
                ("INVALID", "FDS_UNAVAILABLE"), ("NOSCORE", "FDS_UNAVAILABLE"), ("SCORE", "FDS_UNAVAILABLE"),
                ("TIMEOUT", "FDS_UNAVAILABLE"),
            ):
                number = "RQ-FDS-" + suffix
                start = time.monotonic()
                status, body = post(number)
                expect((status, body.get("code")), (503, code), suffix + " response")
                if suffix == "TIMEOUT":
                    expect(4.5 <= time.monotonic() - start < 8.5, True, "FDS response timeout")
                expect(received[-1], ("/predict", {"requestNo": number, "amount": 100000}, pending, None, None),
                       suffix + " committed DB1 receipt and exact AI request without auth headers")
                expect(receipt(number), pending, suffix + " DB1 remains pending")
                expect(snapshot(), before, suffix + " DB2 unchanged")
            expect(len(core_posts), base_posts, "no LedgerClient POST on failed or incomplete FDS")

            status, body = post("RQ-FDS-HOLD")
            expect((status, body.get("code")), (503, "RESULT_UNCONFIRMED"), "pending replay is conservative")
            expect(receipt("RQ-FDS-HOLD"), pending, "replay leaves pending state")

            # 기존 응답 유실처럼 DB2에 이미 거래가 들어간 상태를 만든다.
            number = "RQ-FDS-PRIOR"
            request = dict(requestNo=number, accountId=1, requestType="출금", amount=2)
            sql(external, f"""
                INSERT INTO transfer(request_no, account_id, request_type, amount, status, created_at)
                VALUES ('{number}',1,'출금',2,'처리중',CURRENT_TIMESTAMP);
                INSERT INTO transfer_intent(request_no, member_id) VALUES ('{number}',7);
                """)
            expect(call_core(request)[0], 200, "prior request committed on core")
            before_prior_retry = snapshot()
            count = len(received)
            status, body = post(number, 2)
            expect((status, body.get("status")), (200, "완료"), "prior core commit is recovered independently of FDS")
            expect(receipt(number), "완료|f|f|t", "prior pending receipt completed")
            expect(len(received), count, "committed result is recovered without FDS")
            expect(snapshot(), before_prior_retry, "prior debit remains exactly as posted")

            count = len(received)
            status, body = post("RQ-W", 100)
            expect((status, body.get("status")), (200, "완료"), "completed request returns original result")
            expect(len(received), count, "completed replay skips FDS")
            expect(len(core_posts), base_posts, "no core POST during replay")
        finally:
            ai.shutdown()

    status, body = post("RQ-FDS-DOWN")
    expect((status, body.get("code")), (503, "FDS_UNAVAILABLE"), "connection refused")
    expect(receipt("RQ-FDS-DOWN"), pending, "connection refusal leaves DB1 pending")
    expect(snapshot(), before_prior_retry, "connection refusal leaves DB2 unchanged")
    expect(len(core_posts), base_posts, "connection refusal makes no core POST")
    number = "RQ-FDS-DOWN-RECOVER"
    sql(external, f"""
        INSERT INTO transfer(request_no, account_id, request_type, amount, status, created_at)
        VALUES ('{number}',1,'출금',2,'처리중',CURRENT_TIMESTAMP);
        INSERT INTO transfer_intent(request_no, member_id) VALUES ('{number}',7);
        """)
    expect(call_core(dict(requestNo=number, accountId=1, requestType="출금", amount=2))[0], 200,
           "fixture prior commit while FDS server is down")
    after_core = snapshot()
    status, body = post(number, 2)
    expect((status, body.get("status")), (200, "완료"), "recover despite connection refused at FDS endpoint")
    expect((snapshot(), len(core_posts)), (after_core, base_posts), "outage recovery adds no DB2 write")
    return checks
