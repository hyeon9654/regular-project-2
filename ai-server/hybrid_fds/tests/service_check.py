"""Whole path on real servers. From ai-server:

FDS_SHADOW_TEST_REDIS_EXE=<redis-server> PG_BIN=<postgresql/bin> python -B -m hybrid_fds.tests.service_check flow
... service_check recovery | failures | restarts

Needs both boot jars: gradlew bootJar in external-server and internal-server.
"""
import contextlib
import hashlib
import json
import os
import re
import subprocess
import sys
import time
import uuid
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime, timedelta, timezone

from hybrid_fds.tests.service_stack import (AI, DB1, DB2, RECIPIENT, Redis, listening, free_port, stack,
                                            stop_process, wait_for)

JOB, RESULT, WORKER = "fds:shadow:v1:job:", "fds:shadow:v1:result:", "fds:shadow:v1:worker"
SEEN, STATS, FDS_JOB = "fds:shadow:v1:seen:", "fds:shadow:v1:stats", "ai:jobs:fds:job:"
SCORE = {"NORMAL": 0.1, "LOW": 0.75, "HIGH": 0.9}
KST = timezone(timedelta(hours=9))
CHECKS = []


def expect(ok, label, detail=""):
    if not ok:
        raise AssertionError(f"{label}: {detail}")
    CHECKS.append(label)
    print("ok  ", label, flush=True)


def account(s, account_id, member, number, opened="400 days", zone="Asia/Seoul"):
    """The same fictitious account in both databases, with money in the ledger."""
    s.sql(DB2, f"""
        SET TIME ZONE '{zone}';
        INSERT INTO member(member_id, name, birth_date, created_at) OVERRIDING SYSTEM VALUE
          VALUES ({member}, '가상고객', '1990-01-01', now() - interval '900 days') ON CONFLICT DO NOTHING;
        INSERT INTO account(account_id, account_no, member_id, password_hash, created_at) OVERRIDING SYSTEM VALUE
          VALUES ({account_id}, '{number}', {member}, crypt('1234', gen_salt('bf', 10)), now() - interval '{opened}');
        INSERT INTO ledger(entry_id, tx_no, account_id, entry_type, amount, balance_after, created_at)
          OVERRIDING SYSTEM VALUE VALUES ({account_id}, 'OPEN-{account_id}', {account_id}, '입금', 900000000000,
          900000000000, now() - interval '{opened}');
        SELECT setval(pg_get_serial_sequence('ledger', 'entry_id'), 100000);""")
    # The nightly copy keeps the original opening time, and a different value would block the completion.
    s.sql(DB1, "INSERT INTO account(account_id, account_no, member_id, created_at) VALUES ("
          + s.sql(DB2, f"SELECT format('%s, %L, %s, %L', account_id, account_no, member_id, created_at) "
                       f"FROM account WHERE account_id = {account_id}") + ")")


def past(s, account_id, count, every="2 days", amount=12000, to=RECIPIENT, status="완료", tag="", zone="Asia/Seoul"):
    """Completed transfers, the newest one `every` ago. DB1 needs a ledger row for each."""
    done = status == "완료"
    s.sql(DB1, f"""SET TIME ZONE '{zone}';
        CREATE TEMP TABLE rows AS SELECT n, 'P{account_id}{tag}-' || n AS code,
            now()::timestamp - n * interval '{every}' AS at, {amount} + n % 5 * 500 AS amount
            FROM generate_series(1, {count}) n;
        {f'''INSERT INTO ledger(entry_id, tx_no, account_id, entry_type, amount, balance_after, counterparty_account_no,
            occurred_at) SELECT (SELECT coalesce(max(entry_id), 5000000) FROM ledger) + n, code, {account_id}, '이체출금',
            amount, 1, '{to}', at FROM rows;''' if done else ''}
        INSERT INTO transfer(request_no, account_id, request_type, amount, to_account_no, status, result_tx_no,
            created_at, processed_at) SELECT code, {account_id}, '이체', amount, '{to}', '{status}',
            {'code' if done else 'NULL'}, at, {"NULL" if status == '처리중' else "at + interval '3 seconds'"} FROM rows;""")


def pay(s, number, member, account_id, amount, to=RECIPIENT, seconds=60):
    """What the customer app does: ask the check first, then send the transfer once it is ready."""
    codes = []
    end = time.monotonic() + seconds
    while time.monotonic() < end:
        status, body = s.transfer(number, member, account_id, amount, to, preflight=True)
        codes.append(body.get("code") or "READY")
        if codes[-1] != "FDS_PENDING":
            break
        time.sleep(0.2)
    if codes[-1] == "READY":
        status, body = s.transfer(number, member, account_id, amount, to)
        codes.append(body.get("status") or body.get("code"))
    return [c for i, c in enumerate(codes) if i == 0 or c != codes[i - 1]]


def answer(s, number, level, says=None):
    """Play the V2 worker, so that a check can choose the level. The stored fields are those of job_worker.py."""
    client = s.redis.client

    def find():
        for key in client.scan_iter(match=FDS_JOB + "*"):
            raw = client.hget(key, "payload")
            if raw and json.loads(raw)["requestNo"] == number:
                return key
    key = wait_for(find, 10, f"{number} has no FDS job")
    client.lrem("ai:jobs:fds:ready", 0, key.removeprefix(FDS_JOB))
    if level == "FAILED":
        client.hset(key, "status", "FAILED")
    else:
        client.hset(key, mapping={"status": "SUCCEEDED", "result": json.dumps({
            "requestNo": says or number, "status": "evaluated", "riskScore": SCORE[level],
            "isSuspicious": level != "NORMAL", "riskLevel": level})})
    client.hdel(key, "payload")
    client.expire(key, 86_400)
    return key.removeprefix(FDS_JOB)


def ask(s, number, member, source, amount=12500, level="LOW", to=RECIPIENT):
    """One request and nothing more: the customer leaves the screen before V2 answers."""
    code = s.transfer(number, member, source, amount, to, preflight=True)[1].get("code")
    assert code == "FDS_PENDING", (number, code)
    return answer(s, number, level)


def v2_of(s, number):
    for key in s.redis.client.scan_iter(match="ai:jobs:fds:job:*"):
        raw = s.redis.client.hget(key, "result")
        if raw and json.loads(raw)["requestNo"] == number:
            return key.rsplit(":", 1)[1], json.loads(raw)
    return None, None


def shadow_of(s, number, seconds=30, client=None):
    client = client or s.redis.client
    job_id, _ = wait_for(lambda: v2_of(s, number)[0] and v2_of(s, number), 40, f"{number} has no V2 result")
    raw = wait_for(lambda: client.get(RESULT + job_id), seconds, f"{number} has no shadow result")
    return job_id, json.loads(raw)


def shadow_keys(client):
    return sorted(client.scan_iter(match="fds:shadow:*"))


def start_all(s, shadow, **edge):
    s.start_core()
    s.start_edge(shadow=shadow, **edge)
    s.wait_server(s.core, s.core_port, "server2")
    s.wait_server(s.edge, s.edge_port, "server1")


def switch_edge(s, **options):
    s.start_edge(**options)
    s.wait_server(s.edge, s.edge_port, "server1")


def queued_payloads(s, count):
    keys = wait_for(lambda: (k := list(s.redis.client.scan_iter(match=JOB + "*"))) and len(k) >= count and k,
                    15, f"{count} shadow jobs expected")
    found = {}
    for key in keys:
        payload = json.loads(s.redis.client.hget(key, "payload"))
        found[payload["request"]["request_no"]] = (key, payload)
    return found


def customers(s):
    account(s, 1, 700, "110-1001")
    account(s, 2, 700, "110-1002")
    account(s, 3, 701, "110-1003")                      # twin of member 700 for the on/off comparison
    account(s, 4, 701, "110-1004")
    account(s, 5, 702, "110-1005", opened="2 minutes")  # new customer
    account(s, 6, 703, "110-1006")                      # few transactions
    account(s, 7, 704, "110-1007")                      # more than 2,000 transactions
    account(s, 8, 705, "110-1008", opened="10 days")    # short observation
    account(s, 9, 900, RECIPIENT)
    account(s, 10, 706, "110-1010")
    past(s, 10, 30)
    for first, second in ((1, 2), (3, 4)):
        past(s, first, 30, tag="a")
        past(s, second, 20, every="3 days 1 hour", tag="b", to="110-1006")
    past(s, 2, 4, status="거절", tag="r")
    past(s, 2, 3, status="처리중", tag="p")
    past(s, 6, 4)
    past(s, 7, 2300, every="50 minutes")
    past(s, 8, 20, every="8 hours")


def flow():
    with stack() as s:
        customers(s)
        start_all(s, shadow=None)
        off(s)
        payload_checks(s)
        on(s)
        time_zone(s)
        privacy(s)


def off(s):
    s.start_ai(shadow=False)
    s.off = {"normal": pay(s, "OFF-NORMAL", 700, 1, 12500), "large": pay(s, "OFF-LARGE", 700, 1, 1_000_000, "110-1005")}
    s.off_v2 = {k: v2_of(s, "OFF-" + k.upper())[1] for k in s.off}
    expect(s.off["normal"] == ["FDS_PENDING", "READY", "완료"], "기본 설정: 이체 → V2 → 완료", s.off["normal"])
    expect(s.off["large"][-1] == "FDS_HELD", "기본 설정: V2 이상 탐지 → 보류", (s.off["large"], s.off_v2["large"]))
    expect(shadow_keys(s.redis.client) == [], "Shadow 꺼짐: Redis에 Shadow 키가 하나도 없음")
    expect("ShadowJobs" not in s.log("server1"), "Shadow 꺼짐: 서버1에 등록 기능이 만들어지지 않음")
    expect("shadow_worker started" not in s.log("ai") and "FDS shadow is off" in s.log("ai"),
           "Shadow 꺼짐: Shadow Worker가 시작되지 않음")
    s.stop_ai()
    expect(s.ai.returncode == 0 and not listening(s.ai_port), "start.py 정상 종료")


def payload_checks(s):
    """No AI server runs. The test answers for V2 and sets the presence key, so registered jobs stay readable."""
    switch_edge(s, shadow=True)
    ask(s, "NO-WORKER", 700, 1)
    wait_for(lambda: "reason=NO_WORKER" in s.log("server1"), 10, "no NO_WORKER line")
    time.sleep(2)  # past the first attempt of both transfers
    expect(shadow_keys(s.redis.client) == [], "설정 불일치(서버1만 켬): 이상 탐지여도 작업이 쌓이지 않음")
    s.redis.client.set(WORKER, "test", ex=600)
    # OFF-LARGE was detected just before the shadow was switched on, so recovery finds it as well.
    wait_for(lambda: s.log("server1").count("shadow queued") == 2, 45, "no repeat")
    expect(set(queued_payloads(s, 2)) == {"NO-WORKER", "OFF-LARGE"} and "attempt=1 " not in s.log("server1"),
           "작업자가 늦게 켜지면 재시도로 등록 (앱은 다시 묻지 않음)")
    s.redis.client.delete(*s.redis.client.scan_iter(match="fds:shadow:v1:[jrl]*"))

    before = s.history_reads()[0]
    for i in range(5):
        ask(s, f"NORMAL-{i}", 700, 1, level="NORMAL")
    ask(s, "V2-FAILED", 700, 1, level="FAILED")
    s.transfer("V2-OTHER", 700, 1, 12500, preflight=True)
    answer(s, "V2-OTHER", "HIGH", says="someone-else")
    s.transfer("V2-WAITING", 700, 1, 12500, preflight=True)
    wait_for(lambda: "reason=V2_FAILED" in s.log("server1") and "reason=V2_INVALID" in s.log("server1"), 10,
             "unusable V2 results were not dropped")
    time.sleep(2)
    expect(s.history_reads()[0] == before, "정상 거래 5건, V2 실패·불일치·대기: 고객 이력 조회 0건")
    expect(jobs_of(s) == set(), "정상 거래, V2 실패·불일치·대기: Shadow 작업 0건")
    answer(s, "V2-WAITING", "NORMAL")

    requests = {"ON-TWIN": (701, 3, "LOW"), "ON-NEW": (702, 5, "HIGH"), "ON-FEW": (703, 6, "LOW"),
                "ON-MANY": (704, 7, "LOW"), "ON-SHORT": (705, 8, "HIGH")}
    before, asked = s.history_reads()[0], datetime.now(KST)
    s.ids = {number: ask(s, number, member, source, level=level) for number, (member, source, level) in requests.items()}
    jobs = queued_payloads(s, len(requests))
    expect(set(jobs) == set(requests), "V2가 LOW·HIGH로 탐지한 5건만 등록, 앱의 재조회 없음")
    expect(s.history_reads()[0] == before + 5, "이상 거래 5건에 고객 이력 조회 5건")
    key, twin = jobs["ON-TWIN"]
    events = twin["history"]["events"]
    expect(len(events) == 50 and {e["account_id"] for e in events} == {1, 2}, "고객의 모든 계좌 이력을 전달", len(events))
    expect(all(e["status"] == "완료" for e in events) and "ON-TWIN" not in {e["request_no"] for e in events},
           "완료 거래만, 현재 거래 제외")
    t0 = datetime.fromisoformat(twin["request"]["requested_at"])
    expect(all(datetime.fromisoformat(e["processed_at"]) < t0 for e in events), "현재 거래 이후의 기록 제외")
    expect([e["created_at"] for e in events] == sorted(e["created_at"] for e in events)
           and len({e["request_no"] for e in events}) == 50, "시간순 정렬, 중복 없음")
    expect(asked - timedelta(seconds=2) <= t0 <= datetime.now(KST) and t0.utcoffset() == timedelta(hours=9),
           "요청 시각이 실제 시각과 같고 한국 시각으로 표시")
    recipients = {}
    for e in events:
        recipients.setdefault(e["account_id"], set()).add(e["recipient_key"])
    expect(all(len(r) == 1 for r in recipients.values()) and twin["request"]["recipient_key"] in recipients[1],
           "같은 수취인은 작업 안에서 같은 가명", recipients)
    expect(twin["request"]["recipient_key"] != jobs["ON-FEW"][1]["request"]["recipient_key"],
           "다른 작업에서는 같은 수취인도 다른 가명")
    many = jobs["ON-MANY"][1]["history"]
    expect(len(many["events"]) == 2000 and many["complete"] is False, "2,000건 초과: 최근 2,000건만, 불완전 표시")
    expect(max(e["created_at"] for e in many["events"]) > (t0 - timedelta(hours=2)).isoformat(), "잘릴 때 최근 거래를 남김")
    expect(jobs["ON-NEW"][1]["history"]["events"] == [], "신규 고객은 빈 이력")
    stored = json.dumps([p for _, p in jobs.values()], ensure_ascii=False)
    for secret in ("110-", "assword", "가상고객", *(f'"member_id": {m}' for m in range(700, 706))):
        expect(secret not in stored, f"작업 내용에 원본 식별자 없음 ({secret[:12]})")
    allowed = {"request_no", "member_id", "account_id", "request_type", "amount", "recipient_key", "status",
               "created_at", "processed_at", "available_at", "account_owner_id", "requested_at"}
    expect(all(set(row) <= allowed for _, p in jobs.values() for row in (p["request"], *p["history"]["events"])),
           "정해진 거래 항목만 전달")
    expect(0 < s.redis.client.ttl(key) <= 600, "작업 보관 시간 10분 이하")


    s.redis.client.delete(WORKER)  # the real worker would take it for another one and wait


def jobs_of(s):
    return {k.removeprefix(JOB) for k in s.redis.client.scan_iter(match=JOB + "*")}


def fds_id(member, source, amount, number, age, to=RECIPIENT):
    """FdsClient.jobId for an earlier five minute window."""
    text = f"transfer-preflight:{int(time.time()) // 300 - age}:{member}:{source}:{to}:{amount}:{number}"
    return str(uuid.UUID(bytes=hashlib.md5(text.encode()).digest(), version=3))


def store(s, job_id, number, level="LOW", ttl=86_400):
    s.redis.client.hset(FDS_JOB + job_id, mapping={"status": "SUCCEEDED", "result": json.dumps({
        "requestNo": number, "status": "evaluated", "riskScore": SCORE[level], "isSuspicious": level != "NORMAL",
        "riskLevel": level})})
    s.redis.client.expire(FDS_JOB + job_id, ttl)


def recovery():
    """Repeats, a changed job ID, two servers and a restart. The default policy keeps the result readable."""
    with stack() as s:
        customers(s)
        start_all(s, shadow=True, demo=False)
        s.redis.client.set(WORKER, "test", ex=600)
        once_only(s)


def once_only(s):
    client, before = s.redis.client, s.history_reads()[0]
    with ThreadPoolExecutor(6) as pool:
        codes = {r[1]["code"] for r in pool.map(lambda _: s.transfer("SAME", 700, 1, 12500, preflight=True), range(6))}
    answer(s, "SAME", "LOW")
    for _ in range(12):  # the app keeps asking and reads the detected result each time
        codes.add(s.transfer("SAME", 700, 1, 12500, preflight=True)[1]["code"])
        time.sleep(0.2)
    wait_for(lambda: s.history_reads()[0] > before, 10, "no check for the repeated request")
    time.sleep(1.5)
    expect(s.history_reads()[0] == before + 1 and codes == {"FDS_PENDING"},
           "demo-policy 꺼짐, 동시 6건과 재조회 12번: 이력 조회와 검사 1건", (s.history_reads(), before, codes))

    count = int(client.hget(STATS, "accepted"))
    ask(s, "LEFT", 700, 1, level="HIGH")
    wait_for(lambda: int(client.hget(STATS, "accepted")) == count + 1, 10, "no check")
    # Stop server 1 while V2 still works, then let V2 finish. Also place everything that must stay out.
    waiting = {n: s.transfer(n, 700, 1, 12500, preflight=True) for n in ("RESTART-LOW", "RESTART-NORMAL", "RESTART-OPEN")}
    assert all(r[1]["code"] == "FDS_PENDING" for r in waiting.values())
    stop_process(s.edge)
    lines, before = len(s.log("server1")), s.history_reads()[0]
    wanted = {answer(s, "RESTART-LOW", "LOW")}
    answer(s, "RESTART-NORMAL", "NORMAL")
    store(s, fds_id(700, 1, 12500, "LEFT", 1), "LEFT")             # the same transfer in another window
    foreign = str(uuid.uuid4())
    store(s, foreign, "RESTART-NORMAL", "HIGH")                    # another environment, same request number
    store(s, str(uuid.uuid4()), "UNKNOWN-REQUEST", "HIGH")         # another environment, unknown here
    store(s, fds_id(701, 3, 12500, "RESTART-NORMAL", 0), "RESTART-NORMAL", "HIGH")  # other member and account
    s.sql(DB1, """INSERT INTO transfer(request_no, account_id, request_type, amount, to_account_no, status, created_at)
        VALUES ('LONG-AGO', 1, '이체', 12500, '110-2000', '처리중', now() - interval '1 hour');""")
    store(s, fds_id(700, 1, 12500, "LONG-AGO", 0), "LONG-AGO", ttl=80_000)  # finished long before the restart
    client.hset("ai:jobs:market:job:kept", mapping={"status": "SUCCEEDED", "result": "{}"})
    client.hset(FDS_JOB + "not-an-id", mapping={"status": "SUCCEEDED", "result": "{}"})
    filler = client.pipeline(transaction=False)
    for i in range(20_000):  # unrelated keys, so the scan needs many steps
        filler.set(f"filler:{i}", 1)
    filler.execute()
    jobs, calls = jobs_of(s), client.info("commandstats")
    s.start_edge(shadow=True, demo=False)
    first, first_port, s.edge = s.edge, s.edge_port, None
    s.start_edge(shadow=True, demo=False)  # two servers recover the same jobs at the same time
    s.wait_server(first, first_port, "server1")
    s.wait_server(s.edge, s.edge_port, "server1")
    wait_for(lambda: s.log("server1")[lines:].count("recovery finished") == 2, 30, "recovery did not finish")
    after = client.info("commandstats")  # before the test scans by itself again
    wanted.add(answer(s, "RESTART-OPEN", "HIGH"))
    wait_for(lambda: jobs_of(s) - jobs == wanted, 15, f"recovered {jobs_of(s) - jobs}, expected {wanted}")
    time.sleep(7)  # past the first repeat of a server that found the reservation taken
    log = s.log("server1")[lines:]
    expect(jobs_of(s) - jobs == wanted, "서버1 재시작: 꺼진 동안 탐지된 거래와 아직 검사 중이던 거래를 복구")
    expect(s.history_reads()[0] == before + 2, "서버1 두 대가 함께 복구해도 이력 조회와 검사는 거래마다 1건",
           s.history_reads()[0] - before)
    expect("reason=NOT_THIS_DATABASE" in log and foreign not in jobs_of(s), "복구: 다른 환경의 작업은 제외")
    expect(log.count("reason=DUPLICATE") == 2, "복구: 5분 경계로 작업 ID가 달라져도 다시 검사하지 않음")
    expect(client.hget("ai:jobs:market:job:kept", "status") == "SUCCEEDED" and client.exists(FDS_JOB + foreign),
           "복구: 다른 서비스와 환경의 키를 바꾸지 않음")
    scans = after["cmdstat_scan"]["calls"] - calls.get("cmdstat_scan", {}).get("calls", 0)
    expect("cmdstat_keys" not in after and scans <= 220, f"복구: KEYS 없이 SCAN만 사용 (키 2만 개, 서버 두 대 합계 {scans}회)")
    stop_process(first)
    client.delete(*(f"filler:{i}" for i in range(20_000)))


def on(s):
    s.start_ai(shadow=True)
    wait_for(lambda: s.redis.client.exists(WORKER), 30, "shadow worker is not active")
    switch_edge(s, shadow=True)
    expect("shadow_worker started" in s.log("ai") and "job_worker started" in s.log("ai"),
           "start.py 하나로 FastAPI, FDS Worker, Shadow Worker 시작")
    wanted = {"ON-TWIN": ("SUFFICIENT", "NO_SIGNAL"), "ON-NEW": ("INSUFFICIENT", "UNDETERMINED"),
              "ON-FEW": ("INSUFFICIENT", "UNDETERMINED"), "ON-MANY": ("INSUFFICIENT", "UNDETERMINED"),
              "ON-SHORT": ("INSUFFICIENT", "UNDETERMINED")}
    for number, (data, finding) in wanted.items():
        job_id, result = shadow_of(s, number)
        expect(result["state"] == "COMPLETED" and result["data"] == data and result["customerFinding"] == finding,
               f"{number}: 꺼져 있던 동안 쌓인 작업도 검사 완료, {data}/{finding}", result)
    twin = shadow_of(s, "ON-TWIN")[1]
    expect(twin["v2"]["riskLevel"] == "LOW" and twin["customerFinding"] == "NO_SIGNAL",
           "V2 등급과 고객 로그 검사 판단은 따로 기록 (V2 LOW, 검사 신호 없음)", twin)
    results, reads = set(s.redis.client.scan_iter(match=RESULT + "*")), s.history_reads()[0]
    normal = pay(s, "ON-NORMAL", 701, 3, 12500)
    expect(normal[-2:] == s.off["normal"][-2:], "Shadow 켜짐: 정상 거래는 전과 같이 완료", normal)
    expect(v2_of(s, "ON-NORMAL")[1]["riskLevel"] == "NORMAL", "실제 V2: 정상")
    time.sleep(2)
    expect(s.history_reads()[0] == reads and set(s.redis.client.scan_iter(match=RESULT + "*")) == results
           and not jobs_of(s), "실제 V2 정상: 이력 조회, 작업, 결과 모두 0건")
    large = pay(s, "ON-LARGE", 701, 3, 1_000_000, "110-1005")
    expect(large[-1] == s.off["large"][-1] == "FDS_HELD", "Shadow 켜기 전후의 거래 결과가 같음 (보류)", (large, s.off))
    level = {k: (v2_of(s, n)[1]["riskLevel"], s.off_v2[k]["riskLevel"]) for k, n in
             (("normal", "ON-NORMAL"), ("large", "ON-LARGE"))}
    expect(all(a == b for a, b in level.values()), "Shadow 켜기 전후의 V2 위험도가 같음", level)
    job_id, result = shadow_of(s, "ON-LARGE")
    expect(result["customerFinding"] == "SIGNAL" and result["v2"]["riskLevel"] == level["large"][0],
           "큰 금액·새 수취인: Shadow 신호 기록, V2 결과와 같은 작업 ID로 연결", result)
    expect(0 < s.redis.client.ttl(RESULT + job_id) <= 86400 and not s.redis.client.exists(JOB + job_id),
           "검사가 끝나면 이력은 삭제, 결과는 24시간 이하 보관")
    marks = list(s.redis.client.scan_iter(match=SEEN + "*"))
    expect(marks and all(0 < s.redis.client.ttl(k) <= 86400 and s.redis.client.get(k) == "done" for k in marks),
           "중복 방지 표시는 24시간 이하, 거래 정보 없음")
    # The app asks once and never again.
    s.transfer("ON-ONCE", 706, 10, 1_000_000, "110-1005", preflight=True)
    result = shadow_of(s, "ON-ONCE")[1]
    expect(result["state"] == "COMPLETED" and v2_of(s, "ON-ONCE")[1]["riskLevel"] != "NORMAL",
           "실제 V2 이상 탐지: 앱이 다시 묻지 않아도 검사 완료", result)
    incidents = {n: s.sql(DB1, f"""SELECT count(*) FROM incident JOIN transfer USING (request_id)
        WHERE request_no = '{n}'""") for n in ("ON-LARGE", "ON-ONCE")}
    expect(incidents == {"ON-LARGE": "1", "ON-ONCE": "0"},
           "알려진 한계: 앱이 다시 묻지 않으면 기존 사건 등록은 실행되지 않음", incidents)
    report = subprocess.run([sys.executable, "-m", "hybrid_fds.report", "--request", "ON-LARGE"], cwd=AI,
                            capture_output=True, encoding="utf8", env={**os.environ, "PYTHONUTF8": "1",
                            "AI_JOBS_REDIS_URL": s.redis.url, "FDS_SHADOW_ENABLED": "true"})
    expect(report.returncode == 0 and "V2 등급 LOW | 고객 로그 검사 신호 있음" in report.stdout and "Shadow Worker: 실행 중" in report.stdout,
           "상태 확인 명령으로 요청번호의 결과 조회", report.stdout + report.stderr)
    print(report.stdout)


def time_zone(s):
    """Server 1 in UTC with rows written by a UTC session. The instants must not move."""
    account(s, 20, 720, "110-1020", zone="UTC")
    past(s, 20, 15, every="3 days", zone="UTC")
    switch_edge(s, shadow=True, zone="UTC")
    s.stop_ai()
    wait_for(lambda: not s.redis.client.exists(WORKER), 20, "worker key did not end")
    s.redis.client.set(WORKER, "test", ex=60)
    ask(s, "UTC-1", 720, 20)
    payload = queued_payloads(s, 1)["UTC-1"][1]
    t0, last = (datetime.fromisoformat(x) for x in (payload["request"]["requested_at"],
                                                    payload["history"]["events"][-1]["created_at"]))
    expect(abs((datetime.now(KST) - t0).total_seconds()) < 20 and t0.utcoffset() == timedelta(hours=9),
           "서버1이 UTC여도 요청 시각이 정확하고 한국 시각으로 표시", t0)
    expect(abs((t0 - last) - timedelta(days=3)) < timedelta(minutes=5), "서버1이 UTC여도 과거 거래 시각이 정확", last)
    # Korean midnight stored as UTC wall clock: 15:00 of the previous day.
    s.sql(DB1, """UPDATE transfer SET created_at = date_trunc('day', created_at) + interval '14:59:59.5',
        processed_at = date_trunc('day', created_at) + interval '15:00:01' WHERE request_no = 'P20-2';""")
    ask(s, "UTC-2", 720, 20)
    event = queued_payloads(s, 2)["UTC-2"][1]["history"]["events"][-2]
    expect(event["created_at"].endswith("T23:59:59.500000+09:00") and event["processed_at"].endswith("T00:00:01.000000+09:00")
           and event["processed_at"][:10] > event["created_at"][:10], "한국 자정을 넘는 거래의 날짜 경계", event)
    s.redis.client.delete(WORKER)


def privacy(s):
    ours = "\n".join(line for line in s.log("server1").splitlines() if "ShadowJobs" in line)
    shadow = "\n".join(line for line in s.log("ai").splitlines() if "shadow" in line.lower())
    expect(ours and shadow, "Shadow 로그가 남음")
    for secret in ("110-", "ON-", "OFF-", "RESTART-", "가상고객", "cp_", s.redis.password, s.app_password):
        expect(secret not in ours + shadow, "Shadow 로그에 식별자·비밀번호 없음")
    stored = "".join(s.redis.client.get(k) for k in s.redis.client.scan_iter(match=RESULT + "*"))
    expect(stored and not re.search(r"110-|ON-|cp_|1000000|12500", stored), "저장된 결과에 식별자·금액 없음")


# ----- failures -----
def worker_pid(s, name):
    return int(re.findall(name + r" started \(pid (\d+)\)", s.log("ai"))[-1])


def kill(pid):
    subprocess.run(["taskkill", "/F", "/T", "/PID", str(pid)] if sys.platform == "win32" else ["kill", "-9", str(pid)],
                   capture_output=True, check=True)


def alive(pid):
    listed = subprocess.run(["tasklist", "/FI", f"PID eq {pid}", "/NH"] if sys.platform == "win32"
                            else ["ps", "-p", str(pid), "-o", "pid="], capture_output=True, encoding="utf8", errors="replace")
    return str(pid) in listed.stdout


def detect(s, number, member=700, source=1):
    """One request that the real V2 marks as suspicious. The customer app does not ask again."""
    started = time.monotonic()
    code = s.transfer(number, member, source, 1_000_000, "110-3000", preflight=True)[1].get("code")
    assert code == "FDS_PENDING", (number, code)
    return time.monotonic() - started


@contextlib.contextmanager
def with_dedicated_redis():
    with stack() as s:
        account(s, 1, 700, "110-1001")
        account(s, 9, 900, RECIPIENT)
        past(s, 1, 40)
        for i in range(30):
            account(s, 100 + i, 800 + i, f"110-3{i:03}")
            past(s, 100 + i, 20)
        dedicated = Redis(s.folder, "shadow-redis")
        s.closers.append(dedicated.stop)
        # Shorter repeats than the default 5, 30, 120 seconds, so that giving up can be seen in the test.
        start_all(s, shadow=True, shadow_url=dedicated.url,
                  properties=["--fink.fds.shadow.max-waiting=5", "--fink.fds.shadow.retry-seconds=5,10,15"])
        s.start_ai(shadow=True, shadow_url=dedicated.url)
        yield s, dedicated


def failures():
    with with_dedicated_redis() as (s, dedicated):
        dedicated_redis(s, dedicated)
        history_failures(s, dedicated)


def restarts():
    with with_dedicated_redis() as (s, dedicated):
        wait_for(lambda: dedicated.client.exists(WORKER), 30, "shadow worker is not active")
        worker_failures(s, dedicated)
        duplicate_starts(s, dedicated)
        shared_redis_outage(s, dedicated)


def checked(s, number, shadow, seconds=40):
    return shadow_of(s, number, seconds, shadow.client)[1]["state"] == "COMPLETED"


def dedicated_redis(s, shadow):
    wait_for(lambda: shadow.client.exists(WORKER), 30, "shadow worker is not active")
    done = ["FDS_PENDING", "READY", "완료"]
    expect(pay(s, "D-1", 700, 1, 12500) == done, "전용 Redis: 정상 이체 완료")
    detect(s, "D-1X")
    expect(checked(s, "D-1X", shadow), "전용 Redis: V2 결과는 FDS Redis에서 읽고 검사는 전용 Redis에 등록")
    expect(shadow_keys(s.redis.client) == [] and shadow_keys(shadow.client), "전용 Redis: FDS Redis에는 Shadow 키 없음")

    shadow.client.config_set("maxmemory", int(shadow.client.info("memory")["used_memory"] / 0.8))
    detect(s, "D-2X")
    expect(pay(s, "D-2", 700, 1, 12600) == done, "Shadow Redis 메모리 70% 초과: 이체 완료")
    wait_for(lambda: "reason=REDIS_MEMORY" in s.log("server1"), 10, "no memory line")
    expect(not shadow.client.exists(RESULT + v2_of(s, "D-2X")[0]), "Shadow Redis 메모리 70% 초과: Shadow 등록만 멈춤")
    shadow.client.config_set("maxmemory", 0)
    expect(checked(s, "D-2X", shadow), "메모리가 풀리면 재시도로 검사 완료")

    shadow.stop()
    waited = detect(s, "D-3X")
    expect(waited < 1, f"Shadow Redis 중단: 응답 지연 없음 ({waited * 1000:.0f} ms)")
    expect(pay(s, "D-3", 700, 1, 12700)[-1] == "완료", "Shadow Redis 중단: 이체 완료")
    wait_for(lambda: re.search(r"reason=Redis\w*Exception", s.log("server1")), 10, "the outage was not met")
    shadow.start()
    wait_for(lambda: shadow.client.exists(WORKER), 40, "worker did not come back")
    expect(pay(s, "D-4", 700, 1, 12800) == done, "Shadow Redis 복구 뒤 이체 완료")
    expect(checked(s, "D-3X", shadow), "Shadow Redis 중단 중 탐지된 거래도 복구 뒤 재시도로 검사 완료")

    # A held job keeps the 5 places taken: these V2 results never come.
    for i in range(5):
        shadow.client.hset(f"{JOB}busy-{i}", mapping={"payload": "{}", "attempts": 0, "defers": 0})
        shadow.client.zadd("fds:shadow:v1:leases", {f"busy-{i}": time.time() * 1000 + 60_000})
    accepted = int(shadow.client.hget(STATS, "accepted"))
    # Server 1 stalls above 10 parallel transfers with its default pool, with or without the shadow (see README).
    with ThreadPoolExecutor(8) as pool:
        waits = list(pool.map(lambda i: detect(s, f"B-{i}", 800 + i, 100 + i), range(30)))
    expect(len(waits) == 30, f"대기열 포화·동시 8건씩 이상 거래 30건: 응답은 모두 같음 (최대 {max(waits) * 1000:.0f} ms)")
    wait_for(lambda: "reason=REDIS_QUEUE_FULL" in s.log("server1"), 15, "no full line")
    expect(shadow.client.llen("fds:shadow:v1:ready") == 0 and int(shadow.client.hget(STATS, "accepted")) == accepted,
           "대기열 포화: 새 Shadow 작업을 받지 않음")
    for i in range(5):
        shadow.client.zrem("fds:shadow:v1:leases", f"busy-{i}")
        shadow.client.delete(f"{JOB}busy-{i}")
    wait_for(lambda: int(shadow.client.hget(STATS, "accepted")) == accepted + 30, 40, "the full queue lost checks")
    expect(True, "대기열이 비면 재시도로 30건 모두 등록")


def history_failures(s, shadow):
    # The FDS query does not read account.created_at, so only the shadow history is affected.
    s.sql(DB1, """ALTER TABLE account RENAME TO account_kept;
        CREATE FUNCTION slow(t timestamp) RETURNS timestamp LANGUAGE sql STABLE AS 'SELECT t FROM pg_sleep(5)';
        CREATE VIEW account AS SELECT account_id, account_no, member_id, slow(created_at) AS created_at FROM account_kept;
        GRANT SELECT ON account TO fink_service_app; GRANT EXECUTE ON FUNCTION slow TO fink_service_app;""")
    waited = detect(s, "H-1")
    expect(waited < 1, f"이력 조회 지연: 이체 응답은 기다리지 않음 ({waited * 1000:.0f} ms)")
    wait_for(lambda: "reason=QueryTimeoutException" in s.log("server1") or "reason=DataAccessResourceFailureException"
             in s.log("server1"), 10, "slow history was not cut off")
    expect(True, "이력 조회 지연: 2초 제한으로 중단")
    s.sql(DB1, "ALTER VIEW account RENAME COLUMN created_at TO gone;")
    detect(s, "H-2")
    wait_for(lambda: "reason=BadSqlGrammarException" in s.log("server1"), 15, "no history failure line")
    wait_for(lambda: "reason=GAVE_UP" in s.log("server1"), 50, "the repeats did not end")
    expect(not any(shadow.client.exists(RESULT + v2_of(s, n)[0]) for n in ("H-1", "H-2")),
           "이력 조회 실패가 계속되면 4번 시도한 뒤 그만둠")
    detect(s, "H-3")
    wait_for(lambda: v2_of(s, "H-3")[0], 20, "no V2 result")
    time.sleep(1)
    expect(not [k for k in shadow.client.scan_iter(match=SEEN + "*") if shadow.client.get(k) != "done"],
           "이력 조회 실패: 처리 중 표시를 바로 풀어 다음 시도를 막지 않음")
    s.sql(DB1, "DROP VIEW account; DROP FUNCTION slow; ALTER TABLE account_kept RENAME TO account;")
    expect(checked(s, "H-3", shadow), "이력 조회가 복구되면 재시도로 검사 완료")
    expect(pay(s, "H-4", 700, 1, 12500)[-1] == "완료", "이력 조회 실패 뒤에도 이체 완료")


def worker_failures(s, shadow):
    old = worker_pid(s, "shadow_worker")
    kill(old)
    detect(s, "W-1X")
    expect(pay(s, "W-1", 700, 1, 12500)[-1] == "완료", "Shadow Worker 강제 종료 직후: 이체 완료")
    wait_for(lambda: worker_pid(s, "shadow_worker") != old, 20, "shadow worker was not restarted")
    # The killed worker's key ends within 15 seconds, then the new process becomes active.
    wait_for(lambda: s.log("ai").count("state=ACTIVE") >= 2 and shadow.client.exists(WORKER), 40, "no takeover")
    expect(checked(s, "W-1X", shadow), "Shadow Worker 자동 재시작 뒤 그동안 탐지된 거래도 검사 완료")
    old = worker_pid(s, "job_worker")
    kill(old)
    wait_for(lambda: worker_pid(s, "job_worker") != old, 40, "job_worker was not restarted")
    expect(pay(s, "W-3", 700, 1, 12700)[-1] == "완료", "FDS Worker 자동 재시작 뒤 이체 완료")
    detect(s, "W-3X")
    expect(checked(s, "W-3X", shadow), "FDS Worker 자동 재시작 뒤 이상 거래 검사")
    from hybrid_fds.shadow_queue import ShadowQueue
    queue = ShadowQueue(shadow.client)
    v2_job = v2_of(s, "W-3")[0]
    for name, payload in (("broken", "{"), ("future", None)):
        if payload is None:
            from hybrid_fds.tests.support import shadow_payload
            value = shadow_payload(name)
            value["history"]["events"][0]["created_at"] = "2999-01-01T00:00:00+09:00"
            value["request"]["request_no"] = "W-3"
            payload = json.dumps(value)
        s.redis.client.hset("ai:jobs:fds:job:" + name, mapping=s.redis.client.hgetall("ai:jobs:fds:job:" + v2_job))
        queue.submit(name, payload)
        raw = wait_for(lambda: shadow.client.get(RESULT + name), 15, "bad input has no result")
        expect(json.loads(raw)["state"] == "INVALID", f"잘못된 입력({name}): INVALID로 기록하고 계속", raw)


def duplicate_starts(s, shadow):
    first, first_shadow, first_fds = s.ai, worker_pid(s, "shadow_worker"), worker_pid(s, "job_worker")
    lines = len(s.log("ai"))
    s.start_ai(shadow=True, shadow_url=shadow.url)
    second = s.ai
    wait_for(lambda: "state=STANDBY" in s.log("ai")[lines:] and "Another job_worker.py" in s.log("ai")[lines:], 30,
             "second start.py did not wait")
    expect("job_worker started" not in s.log("ai")[lines:], "start.py를 두 번 실행해도 작업자는 하나만 일함")
    expect(pay(s, "S-1", 700, 1, 12500)[-1] == "완료", "두 번 실행한 상태에서 이체 완료")
    detect(s, "S-1X")
    expect(checked(s, "S-1X", shadow), "두 번 실행한 상태에서 검사도 완료")
    first.kill()
    first.wait()
    wait_for(lambda: not alive(first_shadow), 20, "orphan shadow worker")
    expect(True, "start.py가 강제 종료되면 Shadow Worker도 스스로 종료")
    wait_for(lambda: "state=ACTIVE" in s.log("ai")[lines:], 40, "no shadow takeover")
    detect(s, "S-2X")
    expect(pay(s, "S-2", 700, 1, 12600)[-1] == "완료" and checked(s, "S-2X", shadow), "대기하던 쪽이 이어받아 검사 계속")
    # job_worker.py does not watch its parent, so after a forced end it goes on by itself until someone ends it.
    expect(alive(first_fds) and "job_worker started" not in s.log("ai")[lines:],
           "start.py가 강제 종료되면 기존 job_worker.py는 남아서 계속 일함 (알려진 제한)")
    kill(first_fds)
    wait_for(lambda: "job_worker started" in s.log("ai")[lines:], 40, "no job_worker takeover")
    expect(pay(s, "S-3", 700, 1, 12700)[-1] == "완료", "남은 job_worker.py를 끝내면 대기하던 start.py가 새로 시작")
    port, lines = free_port(), len(s.log("ai"))
    server = subprocess.Popen([sys.executable, "-m", "uvicorn", "start:app", "--port", str(port), "--workers", "2"],
                              cwd=AI, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
                              env={**os.environ, "AI_JOBS_REDIS_URL": s.redis.url, "FDS_SHADOW_ENABLED": "true"})
    try:
        wait_for(lambda: listening(port), 30, "uvicorn did not start")
        time.sleep(2)
        listed = json.loads(subprocess.run(["powershell.exe", "-NoProfile", "-Command",
            "[Console]::OutputEncoding = [Text.Encoding]::UTF8; Get-CimInstance Win32_Process -Filter "
            "\"Name='python.exe'\" | Select-Object ProcessId, ParentProcessId, CommandLine | ConvertTo-Json"],
            capture_output=True, encoding="utf8", errors="replace").stdout) if sys.platform == "win32" else []
        ours = {server.pid}
        for _ in range(4):
            ours |= {row["ProcessId"] for row in listed if row["ParentProcessId"] in ours}
        commands = [row["CommandLine"] or "" for row in listed if row["ProcessId"] in ours]
        expect(len(commands) >= 3 and not any("shadow_worker" in c or "job_worker" in c for c in commands),
               "uvicorn 다중 Worker로 켜면 작업자가 하나도 늘지 않음", commands)
    finally:
        kill(server.pid)
    assert second is s.ai


def shared_redis_outage(s, shadow):
    s.stop_ai()
    lines = len(s.log("server1"))
    detect(s, "R-0")  # still waiting for V2 when the FDS Redis ends
    s.redis.stop()
    code = s.transfer("R-1", 700, 1, 12500, preflight=True)[1]["code"]
    expect(code == "FDS_UNAVAILABLE", "FDS Redis 중단: 기존과 같이 FDS_UNAVAILABLE", code)
    wait_for(lambda: "reason=FDS_READ_" in s.log("server1")[lines:], 10, "the outage was not met")
    expect(True, "FDS Redis 중단: 결과 확인은 쉬었다가 계속")
    s.redis.start()
    # The test Redis keeps nothing on disk, so the waiting job is gone.
    wait_for(lambda: "reason=V2_MISSING" in s.log("server1")[lines:], 15, "the lost job was not dropped")
    expect(True, "FDS Redis가 작업을 잃으면 기다리던 검사도 버림")
    s.start_ai(shadow=True, shadow_url=shadow.url)
    expect(pay(s, "R-1", 700, 1, 12500)[-1] == "완료", "FDS Redis 복구 뒤 같은 이체 완료")
    wait_for(lambda: shadow.client.exists(WORKER), 40, "no shadow worker")
    detect(s, "R-2")
    expect(checked(s, "R-2", shadow), "FDS Redis 복구 뒤 결과 확인과 검사 재개")
    s.redis.stop()
    expect(listening(s.ai_port) and s.ai.poll() is None, "FDS Redis 중단: FastAPI는 계속 동작")
    s.redis.start()
    wait_for(lambda: s.redis.client.exists("ai:worker:heartbeat"), 40, "job_worker did not reconnect")
    expect(pay(s, "R-3", 700, 1, 12500)[-1] == "완료", "FDS Redis를 다시 켜면 FDS Worker도 스스로 다시 연결")


if __name__ == "__main__":
    sys.stdout.reconfigure(encoding="utf-8")
    begin = time.time()
    {"flow": flow, "recovery": recovery, "failures": failures, "restarts": restarts}[sys.argv[1]]()
    print(f"{sys.argv[1]}: {len(CHECKS)} checks passed in {time.time() - begin:.0f} s")
