"""Replay the V8 synthetic development data: python -m customer_log_engine.examples.replay_v8 <FINK_FDS_V8>

Reads the training role (fit) only. No tuning, comparison, test or restricted file is opened, no
model runs, and nothing is fitted. Accounts stand in for customers, because the data has no customer.
Every past event counts as completed and visible 60 seconds after the request.
"""
import argparse
from datetime import datetime, timedelta, timezone
import json
from pathlib import Path

import pandas as pd

from .. import RuleEngine
from ..config import CANDIDATE
from ..research_evaluation import compare

# The generator counts seconds from a local midnight.
START = datetime(2025, 1, 1, tzinfo=timezone(timedelta(hours=9)))
LAG, FIRST_DAY, WINDOW = 60, -240 * 86400, 90 * 86400


def stamp(seconds):
    return (START + timedelta(seconds=int(seconds))).isoformat()


def row(x):
    member = int(x.account) + 1
    values = {"request_no": str(x.request), "member_id": member, "account_id": member,
              "request_type": x.kind, "amount": int(x.amount)}
    if x.kind == "이체":
        values["recipient_key"] = f"cp_{int(x.recipient):016x}"
    return values


def load(root, accounts, seed):
    base = root / "phase3/data/development/base"
    fit = pd.read_parquet(base / "split.parquet", columns=["request", "account", "role"],
                          filters=[("role", "=", "fit")])
    chosen = fit.account.drop_duplicates().sort_values().sample(accounts, random_state=seed)
    fit = fit[fit.account.isin(chosen)]
    current = pd.read_parquet(base / "transactions.parquet", filters=[("request", "in", fit.request.tolist())])
    current = current.merge(pd.read_parquet(base / "audit.parquet", columns=["request", "target", "scenario"]),
                            on="request", validate="1:1")
    past = [pd.read_parquet(root / "phase3/data" / name, filters=[("account", "in", chosen.tolist())])
            for name in ("long/prehistory.parquet", "warmup/transactions.parquet")]
    return pd.concat([*past, current]).sort_values(["account", "time"], kind="stable")


def replay(data, engine):
    keep = ("rule_id", "status", "signal", "data_available")
    for _, group in data.groupby("account"):
        items = list(group.itertuples())
        for i, x in enumerate(items):
            if pd.isna(x.target):
                continue
            since = max(FIRST_DAY, x.time - WINDOW)
            events = [{**row(p), "status": "완료", "created_at": stamp(p.time), "processed_at": stamp(p.time + LAG),
                       "available_at": stamp(p.time + LAG)}
                      for p in items[:i] if p.time >= since and p.time + LAG < x.time]
            current = row(x)
            report = engine.inspect({
                "request": {**current, "account_owner_id": current["member_id"], "requested_at": stamp(x.time)},
                "history": {"member_id": current["member_id"], "since": stamp(since), "as_of": stamp(x.time),
                            "complete": True, "trusted": True, "events": events}})
            slim = {"validation": report["validation"], "combination": report["combination"],
                    "profile": {"state": (report["profile"] or {}).get("state")}}
            slim["rules"] = [{k: r[k] for k in keep} for r in report["rules"]]
            slim["candidates"] = {"rules": [{k: r[k] for k in keep} for r in (report["candidates"] or {"rules": []})["rules"]]}
            yield {"id": x.request, "customer": x.account, "y": int(x.target), "report": slim,
                   "segments": [f"SCENARIO_{x.scenario}" if x.target else "NORMAL",
                                "AMOUNT_OVER_3025000" if x.amount > 3_025_000 else "AMOUNT_UP_TO_3025000",
                                f"KIND_{x.kind}"]}


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("root", type=Path)
    parser.add_argument("--accounts", type=int, default=600)
    parser.add_argument("--seed", type=int, default=20261225)
    parser.add_argument("--repeats", type=int, default=300)
    parser.add_argument("--output", type=Path)
    args = parser.parse_args()
    data = load(args.root, args.accounts, args.seed)
    result = compare(replay(data, RuleEngine(candidate_path=CANDIDATE)), repeats=args.repeats, seed=args.seed)
    result = {"data": "FINK_FDS_V8 phase3 development/base role=fit (synthetic)", "accounts": args.accounts,
              "seed": args.seed, "repeats": args.repeats, **result}
    text = json.dumps(result, ensure_ascii=False, indent=1, allow_nan=False)
    if args.output:
        args.output.write_text(text + "\n", encoding="utf-8")
    else:
        print(text)


if __name__ == "__main__":
    main()
