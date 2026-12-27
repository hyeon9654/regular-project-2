"""Deterministic fictitious observations. No credentials, real identifiers or labels."""
from datetime import datetime, timedelta, timezone
import json

from .. import RuleEngine

NOW = datetime(2026, 1, 13, 3, 0, tzinfo=timezone.utc)


def iso(seconds_ago=0):
    return (NOW - timedelta(seconds=seconds_ago)).isoformat()


def feed(rows):
    return {"member_id": 71, "since": iso(90 * 86400), "as_of": iso(),
            "trusted": True, "complete": True, "events": rows}


def history(i, seconds_ago, amount=12000, peer=1):
    return {"request_no": f"old-{i}", "member_id": 71, "account_id": 8,
            "amount": amount, "request_type": "이체", "recipient_key": f"cp_{peer:016x}",
            "created_at": iso(seconds_ago), "status": "완료",
            "processed_at": iso(seconds_ago - 1), "available_at": iso(seconds_ago - 2)}


def example():
    rows = [history(i, i * 86400, 12000 + i % 3 * 1000) for i in range(1, 31)]
    return {
        "request": {"member_id": 71, "account_owner_id": 71, "account_id": 8,
                    "request_no": "demo-A", "requested_at": iso(), "amount": 13000,
                    "request_type": "이체", "recipient_key": "cp_0000000000000001"},
        "history": feed(rows),
    }


def main():
    engine = RuleEngine()
    payload = example()
    baseline = engine.inspect(payload, now=NOW)
    payload["request"].update(amount=160000, recipient_key="cp_000000000000000b")
    payload["history"]["events"].extend(history(50+i, 10+i*15, 160000, 3+i) for i in range(4))
    report = engine.inspect(payload, now=NOW)
    print(json.dumps({"baseline": baseline["signals"], "validation": report["validation"],
                      "evidence": report["signals"], "status": {
                          r["rule_id"]: r["status"] for r in report["rules"]}},
                     ensure_ascii=False, indent=2, allow_nan=False))


if __name__ == "__main__":
    main()
