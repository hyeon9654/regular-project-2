"""One pass over a labelled dataset: every rule, every threshold on the grid and the saved V2 score.

python -m customer_log_engine.policy_study.measure dev|v8 <path> <output.parquet>
The output holds one row per request and stays outside the repository.
"""
import argparse
from concurrent.futures import ProcessPoolExecutor
from datetime import timedelta
from pathlib import Path

import pandas as pd

from ..config import CANDIDATE, load_candidates, load_config
from ..customer_profile import build_profile
from ..log_filter import filter_logs
from ..rules import RULES
from ..rules.candidates import CANDIDATES
from ..rules.common import Context
from ..schemas import KST
from ..validators import Invalid, validate

DAY = 86400
GRID = {
    "CD01": [dict(min_count=10, ratio=r) for r in (1.1, 1.25, 1.5, 2, 3, 5)],
    "CD02": [dict(min_active_days=5, ratio=r) for r in (1.5, 2, 3, 4, 6)],
    "CD03": [dict(window_s=w * 3600, min_count=n) for w in (1, 6, 24) for n in (2, 3)],
    "CD04": [dict(min_gap_s=d * DAY, ratio=r) for d in (7, 14, 21) for r in (3, 5, 10)],
    "CD05": [dict(min_count=10, ratio=r) for r in (1.1, 1.5, 2, 3, 5)],
    "CD06": [dict(window_s=w * 3600, min_share=s) for w in (1, 6, 24) for s in (0.5, 0.8, 1)],
}
CONFIG = load_config()
DEFAULTS = load_candidates(CANDIDATE, CONFIG["policy"])


def label(rule, params):
    return rule + "|" + ",".join(f"{k}={v}" for k, v in params.items())


def transaction(x):
    values = {"request_no": f"r{x.Index}", "member_id": x.account + 1, "account_id": x.account + 1,
              "request_type": x.kind, "amount": int(x.amount)}
    if x.kind == "이체":
        values["recipient_key"] = f"cp_{int(x.peer):016x}"
    return values


def payload(items, i, opened):
    """The view at request time: earlier requests whose processing had already finished."""
    x = items[i]
    since = max(opened, x.at - timedelta(days=CONFIG["policy"]["history_days"]))
    events = [{**transaction(p), "status": "완료", "created_at": p.at.isoformat(),
               "processed_at": p.done.isoformat(), "available_at": p.done.isoformat()}
              for p in items[:i] if p.at >= since and p.done < x.at]
    now = x.at.isoformat()
    return {"request": {**transaction(x), "account_owner_id": x.account + 1, "requested_at": now},
            "history": {"member_id": x.account + 1, "since": since.isoformat(), "as_of": now,
                        "complete": True, "trusted": True, "events": events}}


def measure(data, now):
    """Same steps as RuleEngine.inspect. A test compares the two."""
    policy = CONFIG["policy"]
    inputs = filter_logs(validate(data, now, policy), policy["history_days"])
    profile = build_profile(inputs, policy)
    ctx = Context(inputs, profile)
    same = profile["same_kind"]
    row = {"state": profile["state"], "support": profile["support"], "usual": same["median"] if same else None,
           "new_peer": profile["current_pair"]["count"] == 0 if profile["current_pair"] else None}
    checks = [(k, RULES[k], CONFIG["rules"][k]["params"]) for k in RULES if k.startswith("TX")]
    checks += [(k, CANDIDATES[k], DEFAULTS[k]["params"]) for k in CANDIDATES]
    checks += [(label(k, p), CANDIDATES[k], p) for k, grid in GRID.items() for p in grid]
    for name, rule, params in checks:
        # 1 signal, 0 checked without signal, -1 could not be checked
        status = rule.check(ctx, **params).status.value
        row[name] = {"FAIL": 1, "PASS": 0}.get(status, -1)
    return row


def measure_accounts(frame):
    rows = []
    for _, group in frame.groupby("account", sort=False):
        items = list(group.itertuples())
        opened = items[0].opened
        for i, x in enumerate(items):
            if x.query:
                try:
                    rows.append({"id": x.Index, **measure(payload(items, i, opened), x.at)})
                except Invalid as error:
                    # Invalid can not cross a process boundary. Stop with its reason, never skip the row.
                    raise ValueError(f"{error.issue.field} {error.issue.code}") from None
    return rows


def dev(path):
    """FDS V4/V5 development streams: status and processing time exist, so V2 applies unchanged."""
    root = Path(path)
    raw = pd.read_parquet(root)
    if "request_id" in raw:
        raw = raw.set_index("request_id")
    if not raw.status.eq("완료").all() or not set(raw.split) <= {"warmup", "validation"}:
        raise ValueError("unexpected split or status")
    names = [root.parent / (root.stem.replace("_events", "") + "_scenarios.parquet"),
             root.parents[1] / "metadata" / root.name]
    meta = pd.read_parquet(next(p for p in names if p.exists()))
    meta = meta.set_index("request_id") if "request_id" in meta else meta
    scenario = meta["scenario_id" if "scenario_id" in meta else "scenario"].reindex(raw.index)
    out = pd.DataFrame({
        "account": pd.factorize(raw.account_id)[0], "kind": raw.request_type, "amount": raw.amount,
        "peer": pd.factorize(raw.to_account_no)[0], "at": raw.created_at.dt.floor("us").dt.tz_localize(KST),
        "done": raw.processed_at.dt.floor("us").dt.tz_localize(KST), "query": raw.split.eq("validation"),
        "y": raw.target, "scenario": scenario.astype(str), "v2": v2_scores(raw)}, index=raw.index)
    # The first observed request stands in for the unknown opening date.
    out["opened"] = out.groupby("account")["at"].transform("min") - timedelta(seconds=1)
    return out


def v2_scores(raw):
    from fds.model import load_model
    from fds_model.features import compute_features
    from fds_model.legacy import rebuild_legacy
    raw = raw.copy()
    raw["to_account_no"] = raw.to_account_no.astype("string")
    for name in ("created_at", "processed_at"):
        raw[name] = raw[name].astype("datetime64[ns]")
    model = load_model()
    features = raw[["amount", "request_type"]].join(rebuild_legacy(raw)).join(compute_features(raw))[model.features]
    features["request_type"] = pd.Categorical(features["request_type"], categories=model.categories)
    return pd.Series(model.booster.predict(features, num_threads=model.threads, validate_features=True), index=raw.index)


def v8(path):
    from ..examples.replay_v8 import FIRST_DAY, LAG, START, load
    raw = load(Path(path), 1000, 20261225)
    at = (START + pd.to_timedelta(raw.time, unit="s")).dt.floor("s")
    out = pd.DataFrame({"account": raw.account, "kind": raw.kind, "amount": raw.amount, "peer": raw.recipient, "at": at,
                        "done": at + timedelta(seconds=LAG), "query": raw.target.notna(), "y": raw.target,
                        "scenario": raw.scenario.astype(str), "v2": float("nan")})
    out.index = raw.request.astype(str)
    return out.assign(opened=START + timedelta(seconds=FIRST_DAY))


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("kind", choices=("dev", "v8"))
    parser.add_argument("path")
    parser.add_argument("output", type=Path)
    parser.add_argument("--workers", type=int, default=6)
    args = parser.parse_args()
    data = (dev if args.kind == "dev" else v8)(args.path).sort_values(["account", "at"], kind="stable")
    parts = [data[data.account % (args.workers * 4) == k] for k in range(args.workers * 4)]
    with ProcessPoolExecutor(args.workers) as pool:
        rows = [row for part in pool.map(measure_accounts, parts) for row in part]
    keep = data.loc[data["query"], ["account", "kind", "amount", "y", "scenario", "v2"]]
    result = keep.join(pd.DataFrame(rows).set_index("id"), validate="1:1")
    result.to_parquet(args.output)
    print(len(result), int(result.y.sum()), result.state.value_counts().to_dict())


if __name__ == "__main__":
    main()
