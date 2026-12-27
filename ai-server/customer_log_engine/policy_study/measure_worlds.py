"""Rules, behaviour inputs and the saved V2 score for every evaluated transfer of a world.

python -m customer_log_engine.policy_study.measure_worlds <output folder> <seed>:<condition> ... [--from-day 90]
"""
import argparse
from concurrent.futures import ProcessPoolExecutor
from datetime import timedelta
import hashlib
import json
from pathlib import Path

import pandas as pd

from .measure import CONFIG, v2_scores
from .worlds import SETTINGS, world
from ..customer_profile import build_profile
from ..log_filter import filter_logs
from ..personal_study.features import behaviour, rule_results
from ..schemas import KST
from ..validators import Invalid, validate

POLICY = CONFIG["policy"]
PERSONAL = json.loads((Path(__file__).parents[1] / "personal_study/plan.json").read_text(encoding="utf-8"))
CONDITIONS = SETTINGS["rule_evaluation"]["conditions"] | PERSONAL["extra_conditions"]


def transaction(r):
    values = {"request_no": r.Index, "member_id": r.customer + 1, "account_id": r.account, "request_type": r.request_type,
              "amount": r.amount}
    return values | ({"recipient_key": r.peer} if r.request_type == "이체" else {})


def event(r):
    done = r.done.isoformat()
    return {**transaction(r), "status": "완료", "created_at": r.at.isoformat(), "processed_at": done, "available_at": done}


def view(rows, events, i):
    """What a worker could know at the request: completed requests of all accounts of the customer."""
    x = rows[i]
    since = max(x.opened, x.at - timedelta(days=POLICY["history_days"]))
    now = x.at.isoformat()
    request = {**transaction(x), "account_owner_id": x.customer + 1, "requested_at": now}
    if since >= x.at:
        return {"request": request}
    past = [e for r, e in zip(rows[:i], events) if r.status == "완료" and r.at >= since and r.done < x.at]
    return {"request": request, "history": {"member_id": x.customer + 1, "since": since.isoformat(), "as_of": now,
                                            "complete": True, "trusted": True, "events": past}}


def measure_part(part):
    out = []
    for _, group in part.groupby("customer", sort=False):
        rows = list(group.itertuples())
        events = [event(r) for r in rows]
        for i, x in enumerate(rows):
            if x.query:
                try:
                    inputs = filter_logs(validate(view(rows, events, i), x.at, POLICY), POLICY["history_days"])
                except Invalid as error:
                    raise ValueError(f"{error.issue.field} {error.issue.code}") from None
                profile = build_profile(inputs, POLICY)
                same = profile.get("same_kind")
                out.append({"id": x.Index, "state": profile["state"], "support": profile["support"] or 0,
                            "usual": same["median"] if same else None,
                            **rule_results(inputs, profile, CONFIG), **behaviour(inputs, profile)})
    return out


def prepare(raw, from_day):
    out = raw.assign(account=pd.factorize(raw.account_id)[0] + 1, at=raw.created_at.dt.tz_localize(KST),
                     done=raw.processed_at.dt.tz_localize(KST), opened=raw.opened_at.dt.tz_localize(KST),
                     query=raw.request_type.eq("이체") & raw.day.ge(from_day))
    out["peer"] = ["cp_" + hashlib.sha256(p.encode()).hexdigest()[:16] if isinstance(p, str) else "" for p in raw.to_account_no]
    return out


def run(output, jobs, from_day, workers):
    with ProcessPoolExecutor(workers) as pool:
        built = {job: pool.submit(world, job[0], *CONDITIONS[job[1]]) for job in jobs}
        raws = {job: f.result() for job, f in built.items()}
        scores = {job: pool.submit(v2_inputs, raw) for job, raw in raws.items()}
        parts = {}
        for job, raw in raws.items():
            ready = prepare(raw, from_day)
            parts[job] = [pool.submit(measure_part, ready[ready.customer % 8 == k]) for k in range(8)]
        output.mkdir(parents=True, exist_ok=True)
        for job, raw in raws.items():
            measured = pd.DataFrame([row for part in parts[job] for row in part.result()]).set_index("id")
            keep = raw.loc[measured.index, ["customer", "request_type", "amount", "target", "scenario", "unusual_time", "clock",
                                            "routine_changed", "day"]]
            keep = keep.rename(columns={"customer": "account", "request_type": "kind", "target": "y"})
            result = keep.join(measured).join(scores[job].result().loc[measured.index])
            result.to_parquet(output / f"{job[0]}-{job[1]}.parquet")
            digest = hashlib.sha256(pd.util.hash_pandas_object(raw).to_numpy().tobytes()).hexdigest()[:16]
            print(*job, "requests", len(raw), "transfers", len(result), "anomalies", int(result.y.sum()), "stream", digest)


def v2_inputs(raw):
    from fds_model.features import compute_features
    from fds_model.legacy import rebuild_legacy
    typed = raw.assign(to_account_no=raw.to_account_no.astype("string"))
    for name in ("created_at", "processed_at"):
        typed[name] = typed[name].astype("datetime64[ns]")
    features = rebuild_legacy(typed).join(compute_features(typed)).add_prefix("v2_")
    return features.assign(v2=v2_scores(typed))


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("output", type=Path)
    parser.add_argument("jobs", nargs="+")
    parser.add_argument("--from-day", type=int, default=SETTINGS["evaluate_from_day"])
    parser.add_argument("--workers", type=int, default=14)
    args = parser.parse_args()
    jobs = [(int(seed), name) for seed, name in (job.split(":") for job in args.jobs)]
    run(args.output, jobs, args.from_day, args.workers)


if __name__ == "__main__":
    main()
