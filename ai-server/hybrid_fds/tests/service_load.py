"""Compare server 1 before and after the change, and with the shadow off, on real servers and a shared Redis.

before: every new transfer check starts a customer log check. after: only transfers that V2 detected.
From ai-server, with FDS_SHADOW_TEST_REDIS_EXE and PG_BIN as in service_check:

FINK_TEST_OLD_JAR=<server 1 jar of commit 9f71cb3> python -B -m hybrid_fds.tests.service_load compare <new result folder>
python -B -m hybrid_fds.tests.service_load polls | backlog <new result folder>

The share of large amounts is an assumption of this test, not a rate from the service.
"""
import csv
import json
import os
import re
import statistics
import subprocess
import sys
import threading
import time
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

from hybrid_fds.tests.service_check import (FDS_JOB, RESULT, STATS, WORKER, account, fds_id, past, start_all, store,
                                            switch_edge)
from hybrid_fds.tests.service_stack import DB1, RECIPIENT, stack, stop_process, wait_for

CUSTOMERS = 40
PER_CELL = 100         # requests per setting, share, load and round
ROUNDS = 3             # the order of the settings changes, so slow drift affects all alike
SIZES = (30, 200, 1000)  # past transactions per customer
SHARES = (0, 10, 100)  # percent of requests with a large amount
MODES = ("off", "before", "after")
# Only the test uses these commands, so they can be left out of the counts.
OWN = {"lindex", "zcount", "memory", "config", "client", "auth", "hello", "select", "ping"}


def percentile(values, share):
    ordered = sorted(values)
    return ordered[min(len(ordered) - 1, round(share * (len(ordered) - 1)))]


def busy(client, prefix):
    return client.lindex(prefix + "ready", 0) is not None or client.zcount(prefix + "leases", "-inf", "+inf") > 0


def commands(client):
    """Calls per command, including those inside scripts. The one INFO of this reading is taken out."""
    found = {k.removeprefix("cmdstat_"): v["calls"] for k, v in client.info("commandstats").items()}
    return {k: v for k, v in found.items() if k not in OWN}


class Peak(threading.Thread):
    def __init__(self, client):
        super().__init__(daemon=True)
        self.client, self.halt, self.memory = client, threading.Event(), 0

    def run(self):
        while not self.halt.wait(0.1):
            self.memory = max(self.memory, self.client.memory_stats()["total.allocated"])


def processes():
    text = subprocess.run(["powershell.exe", "-NoProfile", "-Command",
        "Get-CimInstance Win32_Process -Filter \"Name='python.exe' or Name='java.exe'\" | ForEach-Object { "
        "'{0}|{1}|{2}|{3}' -f $_.ProcessId, ($_.KernelModeTime + $_.UserModeTime), $_.WorkingSetSize, $_.CommandLine }"],
        capture_output=True, encoding="utf8", errors="replace").stdout
    found = {}
    for line in text.splitlines():
        parts = line.split("|", 3)
        name = next((n for key, n in (("external-server", "server1"), ("job_worker.py", "job_worker"),
                                      ("shadow_worker", "shadow_worker")) if len(parts) == 4 and key in parts[3]), None)
        if name:
            cpu, memory = found.get(name, (0, 0))
            found[name] = (cpu + int(parts[1]) / 1e7, memory + int(parts[2]) / 2**20)
    return found


def seed(s):
    account(s, 900, 9000, RECIPIENT)
    for i in range(CUSTOMERS):
        account(s, 1000 + i, 1000 + i, f"110-4{i:03}")
        size = SIZES[i % len(SIZES)]
        past(s, 1000 + i, size, every=f"{80 * 1440 // size} minutes")
    # Unrelated customers, so the index and not a small table decides the query time.
    s.sql(DB1, """INSERT INTO account SELECT 100000 + n, '220-' || n, 100000 + n, now() - interval '300 days'
            FROM generate_series(1, 2000) n;
        INSERT INTO transfer(request_no, account_id, request_type, amount, to_account_no, status, created_at, processed_at)
            SELECT 'X' || n, 100001 + n % 2000, '이체', 1000 + n % 90000, '110-2000', '거절',
            now() - n * interval '25 seconds', now() - n * interval '25 seconds' + interval '1 second'
            FROM generate_series(1, 300000) n; ANALYZE;""")


def levels(s, tag):
    """V2 level and shadow state of each transfer of one cell."""
    client, found = s.redis.client, {}
    for key in client.scan_iter(match=FDS_JOB + "*", count=1000):
        raw = client.hget(key, "result")
        result = json.loads(raw) if raw else {}
        if result.get("requestNo", "").startswith(tag):
            shadow = client.get(RESULT + key.removeprefix(FDS_JOB))
            found[result["requestNo"]] = result["riskLevel"], json.loads(shadow) if shadow else None
    return found


def measure(s, mode, round_no, share, parallel):
    client, tag = s.redis.client, f"L{mode}{round_no}-{share}-{parallel}-"
    peak, cpu = Peak(client), processes()
    history, before = s.history_reads(), commands(client)
    peak.start()

    def one(i):
        customer = i % CUSTOMERS
        large = i % 100 < share if share in (0, 100) else i % (100 // share) == 0
        started = time.perf_counter()
        body = s.transfer(f"{tag}{i}", 1000 + customer, 1000 + customer, 1_000_000 + i if large else 12000 + i,
                          "110-4000" if large and customer else RECIPIENT, preflight=True)[1]
        return i, large, (time.perf_counter() - started) * 1000, body.get("code")

    begun = time.perf_counter()
    with ThreadPoolExecutor(parallel) as pool:
        sent = list(pool.map(one, range(PER_CELL)))
    wait_for(lambda: not busy(client, "ai:jobs:fds:"), 60, "V2 is behind")
    v2_done = time.perf_counter() - begun
    time.sleep(1.2)  # two turns of the result reader
    wait_for(lambda: not busy(client, "fds:shadow:v1:"), 60, "shadow is behind")
    after, elapsed = commands(client), time.perf_counter() - begun
    peak.halt.set()
    peak.join()
    used = {k: v - before.get(k, 0) for k, v in after.items()}
    used["info"] -= 1

    def complete():
        found = levels(s, tag)
        assert len(found) == PER_CELL
        wanted = {n for n, (level, _) in found.items() if mode == "before" or mode == "after" and level != "NORMAL"}
        done = all(found[n][1] for n in wanted)
        return (found, wanted) if done or mode != "after" else None
    try:
        found, wanted = wait_for(complete, 45, "checks are missing")  # a later repeat may still add one
    except AssertionError:
        found = levels(s, tag)
        wanted = {n for n, (level, _) in found.items() if level != "NORMAL"}
    calls, spent, rows = (b - a for a, b in zip(history, s.history_reads()))
    end = processes()
    checked = {n for n, (_, shadow) in found.items() if shadow and shadow["state"] == "COMPLETED"}
    detected = {n for n, (level, _) in found.items() if level != "NORMAL"}
    requests = [{"mode": mode, "round": round_no, "large_share": share, "parallel": parallel, "large": int(large),
                 "history": SIZES[i % CUSTOMERS % len(SIZES)], "reply_ms": round(ms, 2), "code": code,
                 "v2_level": found[f"{tag}{i}"][0], "checked": int(f"{tag}{i}" in checked)}
                for i, large, ms, code in sent]
    s.engine += [(mode, shadow["elapsedUs"] / 1000) for _, shadow in found.values() if shadow]
    return requests, {
        "mode": mode, "round": round_no, "large_share": share, "parallel": parallel, "requests": PER_CELL,
        "v2_detected": len(detected), "checks_wanted": len(wanted), "checks_done": len(checked),
        "checks_missed": len(wanted - checked), "checks_of_normal": len(checked - detected),
        "history_queries": calls, "history_db_ms": round(spent, 1), "history_rows": rows,
        "redis_commands": sum(used.values()), "seconds": round(elapsed, 2), "v2_done_s": round(v2_done, 2),
        "redis_peak_mb": round(peak.memory / 2**20, 2),
        **{f"{name}_cpu_s": round(end[name][0] - cpu.get(name, (0, 0))[0], 2) for name in end},
        "commands": json.dumps({k: v for k, v in sorted(used.items()) if v})}


def exact_scores(s, payloads):
    """The same stored FDS payloads through the running FDS worker. Any difference would be a shadow effect."""
    client = s.redis.client
    tag = str(time.time_ns())
    for name, payload in payloads.items():
        client.hset(f"ai:jobs:fds:job:{tag}-{name}", mapping={"status": "QUEUED", "payload": payload})
        client.lpush("ai:jobs:fds:ready", f"{tag}-{name}")
    results = {}
    for name in payloads:
        key = f"ai:jobs:fds:job:{tag}-{name}"
        wait_for(lambda: client.hget(key, "status") == "SUCCEEDED", 60, "no V2 result")
        results[name] = client.hget(key, "result")
        client.delete(key)
    return results


def write(folder, name, data):
    columns = list(dict.fromkeys(k for row in data for k in row))
    with (folder / f"{name}.csv").open("w", newline="", encoding="utf-8-sig") as out:
        writer = csv.DictWriter(out, columns)
        writer.writeheader()
        writer.writerows(data)


def compare(folder):
    old = os.environ["FINK_TEST_OLD_JAR"]
    with stack() as s:
        seed(s)
        start_all(s, shadow=False)
        payloads = {}
        for i in range(40):  # no AI server yet, so the payloads stay readable
            s.transfer(f"SAME-{i}", 1000 + i, 1000 + i, 25_000 * (i + 1), preflight=True)
        for key in s.redis.client.scan_iter(match=FDS_JOB + "*"):
            payload = s.redis.client.hget(key, "payload")
            payloads[json.loads(payload)["requestNo"]] = payload
        requests, runs, scores, s.engine = [], [], {}, []
        for round_no in range(ROUNDS):
            for mode in MODES[round_no:] + MODES[:round_no]:
                s.stop_ai()
                stop_process(s.edge)
                s.redis.client.flushdb()
                os.environ.pop("FINK_TEST_EDGE_JAR", None)
                if mode == "before":
                    os.environ["FINK_TEST_EDGE_JAR"] = old
                s.start_ai(shadow=mode != "off")
                switch_edge(s, shadow=mode != "off")
                if mode != "off":
                    wait_for(lambda: s.redis.client.exists(WORKER), 30, "no shadow worker")
                scores[(round_no, mode)] = exact_scores(s, payloads)
                for i in range(80):  # warm up both servers
                    s.transfer(f"W{mode}{round_no}-{i}", 1000 + i % CUSTOMERS, 1000 + i % CUSTOMERS,
                               1_000_000 if i % 4 == 0 else 9000 + i, preflight=True)
                wait_for(lambda: not busy(s.redis.client, "ai:jobs:fds:"), 60, "V2 is behind")
                time.sleep(2)
                for share in SHARES:
                    for parallel in (1, 8):
                        found, run = measure(s, mode, round_no, share, parallel)
                        requests += found
                        runs.append(run)
                        print(json.dumps({k: v for k, v in run.items() if k != "commands"}), flush=True)
        same = all(value == scores[(0, "off")] for value in scores.values())
        lines = re.findall(r"history=(\d+) complete=\w+ historyMs=(\d+) submitMs=(\d+)", s.log("server1"))
        print("skipped", re.findall(r"skipped reason=(\w+) total=(\d+)", s.log("server1")))
    write(folder, "requests", requests)
    write(folder, "runs", runs)
    table = []
    for share in SHARES:
        for parallel in (1, 8):
            for mode in MODES:
                def cell(rows):
                    return [r for r in rows if (r["mode"], r["large_share"], r["parallel"]) == (mode, share, parallel)]
                reply, total = [r["reply_ms"] for r in cell(requests)], cell(runs)

                def add(name):
                    return sum(r[name] for r in total)
                table.append({
                    "large_share": share, "parallel": parallel, "mode": mode, "requests": len(reply),
                    "reply_mean_ms": round(statistics.mean(reply), 2), "reply_p50_ms": percentile(reply, 0.5),
                    "reply_p95_ms": percentile(reply, 0.95), "reply_max_ms": max(reply),
                    **{k: add(k) for k in ("v2_detected", "checks_wanted", "checks_done", "checks_missed",
                                           "checks_of_normal", "history_queries", "history_rows", "redis_commands")},
                    "history_db_ms": round(add("history_db_ms"), 1),
                    "redis_commands_per_request": round(add("redis_commands") / len(reply), 1),
                    "v2_done_ms_per_request": round(add("v2_done_s") * 1000 / len(reply), 1),
                    "redis_peak_mb": max(r["redis_peak_mb"] for r in total)})
    write(folder, "summary", table)
    for row in table:
        print(*row.values(), sep="\t")
    print("codes", {(m, c): sum(r["mode"] == m and r["code"] == c for r in requests)
                    for m, c in {(r["mode"], r["code"]) for r in requests}})
    for mode in MODES[1:]:
        times = [ms for m, ms in s.engine if m == mode]
        print("engine ms", mode, len(times), round(statistics.mean(times), 2), percentile(times, 0.95))
    for low, high in ((0, 999), (1000, 9999)):
        times = [int(ms) for n, ms, _ in lines if low <= int(n) <= high]
        print("server 1 history ms", low, high, len(times), round(statistics.mean(times), 2), percentile(times, 0.95))
    print(f"V2 results identical over {len(scores)} runs of {len(payloads)} payloads: {same}")
    assert same


def limits(folder, part):
    """How often to look, and what a large backlog does to the queue limit and the repeats."""
    rows = []
    with stack() as s:
        seed(s)
        start_all(s, shadow=False)
        s.start_ai(shadow=True)
        client = s.redis.client
        wait_for(lambda: client.exists(WORKER), 30, "no shadow worker")

        def accepted():
            return int(client.hget(STATS, "accepted") or 0)

        def until(ready, seconds=20):
            end = time.perf_counter() + seconds
            while not ready():
                assert time.perf_counter() < end, "no progress"
                time.sleep(0.01)
            return time.perf_counter()
        for poll in (250, 500, 1000, 2000) if part == "polls" else ():
            switch_edge(s, shadow=True, properties=[f"--fink.fds.shadow.poll-ms={poll}"])
            time.sleep(3 + poll / 500)  # recovery of the earlier jobs
            before = commands(client)
            time.sleep(5)
            idle, delays, looks = commands(client), [], []
            for i in range(25):
                count, reads = accepted(), commands(client).get("hmget", 0)
                body = s.transfer(f"POLL{poll}-{i}", 1001 + i, 1001 + i, 1_000_000, "110-4000", preflight=True)
                assert body[1].get("code") == "FDS_PENDING", (i, body)
                finished = until(lambda: not busy(client, "ai:jobs:fds:"))
                delays.append((until(lambda: accepted() > count) - finished) * 1000)
                looks.append(commands(client).get("hmget", 0) - reads)
            rows.append({"measure": "poll", "poll_ms": poll, "n": len(delays),
                         "idle_reads_in_5s": idle.get("hmget", 0) - before.get("hmget", 0)
                         + idle.get("scan", 0) - before.get("scan", 0),
                         "reads_per_transfer": round(statistics.mean(looks), 1),
                         "delay_mean_ms": round(statistics.mean(delays), 1),
                         "delay_p95_ms": round(percentile(delays, 0.95), 1), "delay_max_ms": round(max(delays), 1)})
            print(rows[-1], flush=True)
        # Server 1 is off while V2 finishes many detected transfers. All of them come back at once.
        for size in (200, 1000) if part == "backlog" else ():
            stop_process(s.edge)
            client.flushdb()
            wait_for(lambda: client.exists(WORKER), 30, "no shadow worker")
            s.sql(DB1, f"""INSERT INTO transfer(request_no, account_id, request_type, amount, to_account_no, status, created_at)
                SELECT 'B{size}-' || n, 1000 + n % {CUSTOMERS}, '이체', 1000000, '110-2000', '처리중', now()
                FROM generate_series(1, {size}) n;""")
            for n in range(1, size + 1):
                customer = 1000 + n % CUSTOMERS
                store(s, fds_id(customer, customer, 1_000_000, f"B{size}-{n}", 0), f"B{size}-{n}")
            lines, reads = len(s.log("server1")), s.history_reads()[0]
            switch_edge(s, shadow=True)
            started, checks = time.perf_counter(), []
            while time.perf_counter() - started < 200:
                checks.append((time.perf_counter() - started, accepted()))
                if checks[-1][1] >= size or "reason=GAVE_UP" in s.log("server1")[lines:]:
                    break
                time.sleep(0.5)
            time.sleep(3)
            rows.append({"measure": "backlog", "n": size, "registered": accepted(),
                         "seconds": round(checks[-1][0], 1), "history_queries": s.history_reads()[0] - reads,
                         "not_completed": sum(json.loads(client.get(k))["state"] != "COMPLETED"
                                              for k in client.scan_iter(match=RESULT + "*")),
                         "skipped": json.dumps(dict(re.findall(r"skipped reason=(\w+) total=(\d+)",
                                                               s.log("server1")[lines:])))})
            print(rows[-1], flush=True)
    write(folder, part, rows)


if __name__ == "__main__":
    sys.stdout.reconfigure(encoding="utf-8")
    begin = time.time()
    target = Path(sys.argv[2])
    target.mkdir(parents=True)
    compare(target) if sys.argv[1] == "compare" else limits(target, sys.argv[1])
    print(f"finished in {time.time() - begin:.0f} s")
