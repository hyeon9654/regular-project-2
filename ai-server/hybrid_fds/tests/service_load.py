"""Compare the real servers with the shadow off and on, under the same load on a shared Redis.

FDS_SHADOW_TEST_REDIS_EXE=<redis-server> PG_BIN=<postgresql/bin> \
python -B -m hybrid_fds.tests.service_load <result folder>
Writes load_requests.csv (one row per request) and load_summary.csv.
"""
import csv
import json
import re
import statistics
import subprocess
import sys
import threading
import time
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

from hybrid_fds.tests.service_check import RESULT, WORKER, account, past, start_all, switch_edge
from hybrid_fds.tests.service_stack import DB1, RECIPIENT, stack, wait_for

CUSTOMERS = 40
PER_ROUND = 200        # requests per setting and round
ROUNDS = 3             # off/on alternate, so slow drift affects both alike
SIZES = (30, 200, 1000)  # past transactions per customer


def percentile(values, share):
    ordered = sorted(values)
    return ordered[min(len(ordered) - 1, round(share * (len(ordered) - 1)))]


class Usage(threading.Thread):
    """CPU time and memory of the server processes, plus the queue lengths."""

    def __init__(self, s):
        super().__init__(daemon=True)
        self.s, self.halt, self.queue, self.fds_queue, self.redis = s, threading.Event(), [], [], []

    def run(self):
        client = self.s.redis.client
        while not self.halt.wait(0.05):
            self.queue.append(client.llen("fds:shadow:v1:ready") + client.zcard("fds:shadow:v1:leases"))
            self.fds_queue.append(client.llen("ai:jobs:fds:ready"))
            self.redis.append(client.info("memory")["used_memory"])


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


def measure(s, mode, round_no, parallel):
    """Time the reply of each new transfer check, and the time until V2 has stored its result."""
    client, rows = s.redis.client, []
    before, usage = processes(), Usage(s)
    usage.start()

    def one(i):
        customer = i % CUSTOMERS
        number = f"L{mode}{round_no}-{parallel}-{i}"
        started = time.perf_counter()
        body = s.transfer(number, 1000 + customer, 1000 + customer, 12000 + i, preflight=True)[1]
        replied = time.perf_counter()
        return number, i, customer, (replied - started) * 1000, body.get("code"), started

    begun = time.perf_counter()
    with ThreadPoolExecutor(parallel) as pool:
        # The transfer path allows many callers. The start rate stays the same in both settings.
        sent = list(pool.map(one, range(PER_ROUND)))
    elapsed = time.perf_counter() - begun
    wait_for(lambda: not client.llen("ai:jobs:fds:ready") and not client.zcard("ai:jobs:fds:leases"), 60, "V2 is behind")
    done = time.perf_counter() - begun
    if mode == "on":
        wait_for(lambda: not client.llen("fds:shadow:v1:ready") and not client.zcard("fds:shadow:v1:leases"), 60,
                 "shadow is behind")
    usage.halt.set()
    usage.join()
    after = processes()
    for number, i, customer, reply_ms, code, _ in sent:
        rows.append({"mode": mode, "round": round_no, "parallel": parallel, "history": SIZES[customer % len(SIZES)],
                     "reply_ms": round(reply_ms, 2), "code": code})
    cost = {f"{name}_{kind}": round(value, 1) for name in after for kind, value in
            (("cpu_s", after[name][0] - before.get(name, (0, 0))[0]), ("memory_mb", after[name][1]))}
    return rows, {"mode": mode, "round": round_no, "parallel": parallel, "seconds": round(elapsed, 2),
                  "v2_all_done_s": round(done, 2), "max_shadow_queue": max(usage.queue, default=0),
                  "max_fds_queue": max(usage.fds_queue, default=0),
                  "max_redis_mb": round(max(usage.redis, default=0) / 2**20, 2), **cost}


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


def main(folder):
    folder.mkdir(parents=True, exist_ok=True)
    with stack() as s:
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
        start_all(s, shadow=False)
        payloads = {}
        for i in range(60):  # no AI server yet, so the payloads stay readable
            s.transfer(f"SAME-{i}", 1000 + i % CUSTOMERS, 1000 + i % CUSTOMERS, 5000 * (i + 1), preflight=True)
        for key in s.redis.client.scan_iter(match="ai:jobs:fds:job:*"):
            payload = s.redis.client.hget(key, "payload")
            payloads[json.loads(payload)["requestNo"]] = payload
        rows, summary, scores, s.mode, s.engine = [], [], {}, "off", []
        for round_no in range(ROUNDS):
            for mode in (("off", "on") if round_no % 2 == 0 else ("on", "off")):
                s.stop_ai()
                s.redis.client.flushdb()
                if s.mode != mode:
                    switch_edge(s, shadow=mode == "on")
                s.mode = mode
                s.start_ai(shadow=mode == "on")
                if mode == "on":
                    wait_for(lambda: s.redis.client.exists(WORKER), 30, "no shadow worker")
                scores[(round_no, mode)] = exact_scores(s, payloads)
                for i in range(80):  # warm up both servers
                    s.transfer(f"W{mode}{round_no}-{i}", 1000 + i % CUSTOMERS, 1000 + i % CUSTOMERS, 9000 + i, preflight=True)
                for parallel in (1, 8):
                    found, cost = measure(s, mode, round_no, parallel)
                    rows += found
                    summary.append(cost)
                    print(json.dumps(cost), flush=True)
                if mode == "on":
                    results = [json.loads(s.redis.client.get(k)) for k in s.redis.client.scan_iter(match=RESULT + "*")]
                    summary[-1]["shadow_results"] = len(results)
                    summary[-1]["shadow_not_completed"] = sum(r["state"] != "COMPLETED" for r in results)
                    s.engine += [r["elapsedUs"] / 1000 for r in results]
                    s.result_bytes = statistics.mean(
                        s.redis.client.memory_usage(k) for k in s.redis.client.scan_iter(match=RESULT + "*"))
        first = scores[(0, "off")]
        same = all(value == first for value in scores.values())
        lines = re.findall(r"history=(\d+) complete=\w+ historyMs=(\d+) submitMs=(\d+)", s.log("server1"))
        skipped = re.findall(r"skipped reason=(\w+) total=(\d+)", s.log("server1"))
    for name, data in (("load_requests", rows), ("load_runs", summary)):
        columns = list(dict.fromkeys(k for row in data for k in row))
        with (folder / f"{name}.csv").open("w", newline="", encoding="utf-8-sig") as out:
            writer = csv.DictWriter(out, columns)
            writer.writeheader()
            writer.writerows(data)
    table = []
    for parallel in (1, 8):
        for mode in ("off", "on"):
            values = [r["reply_ms"] for r in rows if r["mode"] == mode and r["parallel"] == parallel]
            runs = [r for r in summary if r["mode"] == mode and r["parallel"] == parallel]
            table.append(["transfer_reply_ms", parallel, mode, len(values), round(statistics.mean(values), 2),
                          round(percentile(values, 0.5), 2), round(percentile(values, 0.95), 2), round(max(values), 2)])
            per_job = [r["v2_all_done_s"] * 1000 / PER_ROUND for r in runs]
            table.append(["ms_per_request_until_v2_done", parallel, mode, len(per_job), round(statistics.mean(per_job), 2),
                          round(percentile(per_job, 0.5), 2), "", round(max(per_job), 2)])
    for size in ("small", "large"):
        chosen = [x for x in lines if (int(x[0]) >= 1000) == (size == "large")]
        history = [int(x[1]) for x in chosen]
        table.append([f"history_query_ms_{size}", "", "on", len(history), round(statistics.mean(history), 2),
                      percentile(history, 0.5), percentile(history, 0.95), max(history)])
    table.append(["engine_check_ms", "", "on", len(s.engine), round(statistics.mean(s.engine), 2),
                  round(percentile(s.engine, 0.5), 2), round(percentile(s.engine, 0.95), 2), round(max(s.engine), 2)])
    with (folder / "load_summary.csv").open("w", newline="", encoding="utf-8-sig") as out:
        writer = csv.writer(out)
        writer.writerow(["measure", "parallel", "shadow", "n", "mean", "p50", "p95", "max"])
        writer.writerows(table)
    for line in table:
        print(*line, sep="\t")
    print("codes", {(m, c): sum(r["mode"] == m and r["code"] == c for r in rows)
                    for m, c in {(r["mode"], r["code"]) for r in rows}})
    print(f"V2 results identical over {len(scores)} runs of {len(payloads)} payloads: {same}")
    print("skipped", skipped, "result bytes in Redis", round(s.result_bytes))
    assert same


if __name__ == "__main__":
    sys.stdout.reconfigure(encoding="utf-8")
    begin = time.time()
    main(Path(sys.argv[1]))
    print(f"finished in {time.time() - begin:.0f} s")
