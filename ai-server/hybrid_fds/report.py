"""Show the shadow connection, queue and results. Reads only. From ai-server:

python -m hybrid_fds.report                     connection check, queue state and result summary
python -m hybrid_fds.report --recent 10         also the newest results
python -m hybrid_fds.report --request RQ-001    the result of one transfer request number
"""
import argparse
import json
import os
import sys
from collections import Counter
from pathlib import Path

from dotenv import load_dotenv
from redis.exceptions import RedisError

from job_worker import HEALTH_KEY

from .shadow_worker import connections, enabled

NAMES = {
    "COMPLETED": "검사 완료", "INVALID": "입력 오류", "V2_UNAVAILABLE": "V2 결과 없음",
    "ERROR": "검사 오류", "ABANDONED": "작업자 중단",
    "SIGNAL": "신호 있음", "NO_SIGNAL": "신호 없음", "UNDETERMINED": "판단 보류",
    "SUFFICIENT": "이력 충분", "INSUFFICIENT": "이력 부족", "NOT_AVAILABLE": "이력 없음",
}


def stored_results(queue, limit):
    """Newest first. The remaining lifetime orders them because results hold no customer time."""
    keys = []
    for key in queue.redis.scan_iter(match=queue.result_prefix + "*", count=500):
        keys.append(key)
        if len(keys) >= limit:
            break
    found = []
    for start in range(0, len(keys), 500):
        part = keys[start:start + 500]
        pipe = queue.redis.pipeline(transaction=False)
        for key in part:
            pipe.get(key)
            pipe.ttl(key)
        values = pipe.execute()
        found += [(ttl, key.removeprefix(queue.result_prefix), json.loads(raw))
                  for key, raw, ttl in zip(part, values[::2], values[1::2]) if raw]
    return [(job_id, result) for _, job_id, result in sorted(found, key=lambda row: -row[0])]


def signals(result):
    """Rule names with a signal, from the stored record only."""
    return sorted(rule for group in result.get("check", {}).get("groups", ())
                  for rule in group["rules"] if rule != "TX10")


def summary(queue, results, rows):
    redis = queue.redis
    memory = redis.info("memory")
    waiting, running = redis.llen(queue.ready), redis.zcard(queue.leases)
    return {
        "worker": bool(redis.exists(queue.worker)),
        "fds_worker": bool(results.redis.exists(HEALTH_KEY)),
        "waiting": waiting, "running": running,
        "memory_used": memory["used_memory"], "memory_limit": memory.get("maxmemory", 0),
        "counters": {k: int(v) for k, v in sorted(redis.hgetall(queue.stats).items())},
        "states": Counter(r["state"] for _, r in rows),
        "findings": Counter(r["customerFinding"] for _, r in rows if r["state"] == "COMPLETED"),
        "data": Counter(r["data"] for _, r in rows if r["state"] == "COMPLETED"),
    }


def line(job_id, result):
    if result["state"] != "COMPLETED":
        return f"{job_id}  {NAMES.get(result['state'], result['state'])} ({result['reason']})"
    rules = ", ".join(signals(result)) or "-"
    # Two separate statements: V2 decided about the transfer, the customer log check only adds a remark.
    return (f"{job_id}  V2 등급 {result['v2']['riskLevel']} | 고객 로그 검사 {NAMES[result['customerFinding']]}"
            f" | {NAMES[result['data']]} | 규칙 {rules} | {result['elapsedUs'] / 1000:.1f} ms")


def by_request(queue, results, rows, request_no):
    """The FDS job and the shadow result share one ID. The request number is kept in the V2 result only."""
    found = []
    for job_id, result in rows:
        raw = results.redis.hget(results.prefix + job_id, "result")
        if raw and json.loads(raw).get("requestNo") == request_no:
            found.append((job_id, result))
    return found


def counted(values):
    return ", ".join(f"{NAMES.get(k, k)} {n}" for k, n in sorted(values.items())) or "없음"


def main(arguments=None):
    parser = argparse.ArgumentParser(description="고객 로그 Shadow 검사 상태 (읽기 전용)")
    parser.add_argument("--recent", type=int, default=0, metavar="개수")
    parser.add_argument("--request", metavar="요청번호")
    options = parser.parse_args(arguments)
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8")
    load_dotenv(Path(__file__).resolve().parents[1] / ".env")
    print(f"FDS_SHADOW_ENABLED: {'켜짐' if enabled() else '꺼짐'}")
    try:
        queue, results, dedicated = connections()
        queue.redis.ping()
        rows = stored_results(queue, 100_000)
        state = summary(queue, results, rows)
    except ValueError as error:
        print(f"설정 오류: {error}")
        return 2
    except RedisError as error:
        # The message can contain the address. Keep the type only.
        print(f"Redis에 연결할 수 없습니다 ({type(error).__name__})")
        return 1
    print(f"Redis 연결: 정상 ({'Shadow 전용' if dedicated else '기존 FDS Redis와 함께 사용'})")
    print(f"FDS Worker: {'실행 중' if state['fds_worker'] else '신호 없음'}")
    print(f"Shadow Worker: {'실행 중' if state['worker'] else '신호 없음 (Spring이 작업을 등록하지 않음)'}")
    print(f"작업: 대기 {state['waiting']}, 처리·V2 대기 {state['running']}")
    limit = f" / {state['memory_limit'] / 2**20:.0f} MB" if state["memory_limit"] else " (한도 없음)"
    print(f"Redis 메모리: {state['memory_used'] / 2**20:.1f} MB{limit}")
    print(f"누적: {counted(state['counters'])}")
    print(f"보관 중인 결과 {len(rows)}건: {counted(state['states'])}")
    print(f"  고객 로그 검사 판단: {counted(state['findings'])}")
    print(f"  고객 이력: {counted(state['data'])}")
    for job_id, result in rows[:max(0, options.recent)]:
        print(line(job_id, result))
    if options.request:
        found = by_request(queue, results, rows, options.request)
        for job_id, result in found:
            print(line(job_id, result))
        if not found:
            print("이 요청번호의 결과가 없습니다")
            return 3
    return 0


if __name__ == "__main__":
    sys.exit(main())
