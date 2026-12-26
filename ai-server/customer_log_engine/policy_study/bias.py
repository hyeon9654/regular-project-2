"""Does TX05 find fraud, or the way the synthetic labels were made?

python -m customer_log_engine.policy_study.bias twins <DEV.parquet> <seed> <prevalence> <folder>
python -m customer_log_engine.policy_study.bias clock <measured folder> <output.csv>
python -m customer_log_engine.policy_study.bias v2 <research root> <output folder>

"twins" rebuilds a development stream and writes two copies that differ in request times only:
  NOSHIFT  normal requests keep their own time instead of moving to the preferred hour
  EQUAL    normal and anomalous requests both move to the preferred hour
"""
import argparse
import json
from pathlib import Path
from unittest.mock import patch

import numpy as np
import pandas as pd

from .policies import load_policy
from .study import Data, V2_THRESHOLD, tidy

# Families whose request time was changed by the generator. Every other anomaly keeps its time.
TIME = {"DEV": {"activity_time", "compound", "regime_change", "frequency_context"},
        "NOVEL": {"overnight_activity"}, "V8": {"F2", "F5", "F7"}}


def twins(path, seed, prevalence, folder):
    from fds_model import synthetic_v4 as v4
    saved = pd.read_parquet(path)
    saved = saved.set_index("request_id") if "request_id" in saved else saved
    source = {}
    perturb = v4.perturb

    def keep(frame, *args, **kwargs):
        source.update(frame=frame, args=args)
        return perturb(frame, *args, **kwargs)

    with patch.object(v4, "perturb", keep):
        full, meta = v4.development(seed, path.stem, prevalence=prevalence)
    frame, (shift_seed, name, *_) = source["frame"], source["args"]
    for column in ("created_at", "processed_at", "amount", "target", "request_type"):
        if not (full[column].to_numpy() == saved[column].reindex(full.index).to_numpy()).all():
            raise ValueError("the stored stream was not reproduced: " + column)
    # Every random draw is made before the labels are used, so only the switched part changes.
    still, _ = perturb(frame, shift_seed, name, False, True, held_out=True)
    moved, _ = perturb(frame.assign(target=0), shift_seed, name, True, False, held_out=True)
    folder.mkdir(parents=True, exist_ok=True)
    for kind, rows, times in (("NOSHIFT", full.target.eq(0), still), ("EQUAL", full.target.eq(1), moved)):
        copy = full.copy()
        copy.loc[rows, ["created_at", "processed_at"]] = times.loc[rows, ["created_at", "processed_at"]]
        copy.to_parquet(folder / f"{path.stem}-{kind}.parquet")
        meta.to_parquet(folder / f"{path.stem}-{kind}_scenarios.parquet")
        print(path.stem, kind, "changed", int((copy.created_at != full.created_at).sum()), "of", len(copy))


def clock_rows(path):
    d = Data(path.stem, pd.read_parquet(path), load_policy())
    timed = next(v for k, v in TIME.items() if path.stem.startswith(k))
    normal, scenario = d.y == 0, d.frame.scenario.to_numpy()
    touched = np.isin(scenario, list(timed)) & ~normal
    ready = (d.frame["TX05"] != -1).to_numpy()
    for kind, scope in (("ALL", np.ones(len(d.y), bool)), ("TRANSFER", (d.frame.kind == "이체").to_numpy())):
        groups = {"ALL_ANOMALIES": ~normal, "TIME_CHANGED": touched, "TIME_UNCHANGED": ~normal & ~touched}
        groups |= {s: (scenario == s) & ~normal for s in sorted(set(scenario[~normal]))}
        for name, anomalies in groups.items():
            where = scope & ready & (normal | anomalies)
            row = d.metrics(d.hit["TX05"], where)
            flag = d.hit["TX05"] & where
            # Ratio of signal rates. 1 means the rule can not tell anomalies from normal requests.
            tp, p, fp, n = (d.totals(x) for x in (flag & ~normal, where & ~normal, flag & normal, where & normal))
            keep = (p > 0) & (fp > 0)
            ratio = (tp[keep] / p[keep]) / (fp[keep] / n[keep])
            yield {"dataset": path.stem, "scope": kind, "anomalies": name,
                   "eligible_share": float(ready[scope & (normal | anomalies)].mean()),
                   "eligible_anomaly_share": float(ready[scope & anomalies].mean()),
                   **{k: row[k] for k in ("n", "positives", "tp", "fp", "recall", "fpr", "precision")},
                   "rate_ratio": row["recall"] / row["fpr"] if row["fpr"] and row["recall"] is not None else None,
                   "rate_ratio_95": [float(x) for x in np.quantile(ratio, (.025, .975))]}


def ks(a, b):
    a, b = np.sort(a[~np.isnan(a)]), np.sort(b[~np.isnan(b)])
    if not len(a) or not len(b):
        return None
    grid = np.r_[a, b]
    return float(np.abs(np.searchsorted(a, grid, "right") / len(a) - np.searchsorted(b, grid, "right") / len(b)).max())


def v2_check(root, output):
    from fds.model import load_model
    from fds_model.features import compute_features
    from fds_model.legacy import rebuild_legacy
    model = load_model()

    def score(frame):
        x = frame[model.features].copy()
        x["request_type"] = pd.Categorical(x["request_type"], categories=model.categories)
        return model.booster.predict(x, num_threads=model.threads, validate_features=True)

    # Both files hold one split each. The combined file with test rows is never opened.
    valid, train = (pd.read_parquet(root / f"FINK_FDS_V2/data/expanded_{s}.parquet") for s in ("validation", "train"))
    if set(valid.split) != {"validation"} or set(train.split) != {"train"}:
        raise ValueError("unexpected split")
    y, base = valid.target.to_numpy(int), score(valid)
    counts = lambda s, t: {"tp": int(((s >= t) & (y == 1)).sum()), "fp": int(((s >= t) & (y == 0)).sum()),
                           "fn": int(((s < t) & (y == 1)).sum()), "tn": int(((s < t) & (y == 0)).sum())}
    facts = {"rows": len(valid), "positives": int(y.sum()),
             "threshold_0.6974496": counts(base, V2_THRESHOLD), "threshold_0.6927626": counts(base, 0.6927625927972455)}
    # Permute one group of inputs at a time, within validation. The model itself never changes.
    groups = {"amount": ["amount", "amount_ratio_3m", "avg_amount_3m"],
              "recent activity": ["time_since_last_transaction", "transaction_count_10m", "transaction_count_24h", "recent_count_1h"],
              "clock": ["night_flag", "same_hour_count_3m"],
              "recipient": ["same_recipient_count_7d", "same_recipient_amount_7d", "is_new_recipient", "unique_recipients_12h"],
              "deposit": ["last_deposit_amount", "deposit_to_transfer_time", "deposit_to_transfer_ratio"],
              "history size": ["count_3m", "completed_count_3m", "rejected_count_1h"], "type": ["request_type"]}
    if sorted(sum(groups.values(), [])) != sorted(model.features):
        raise ValueError("feature groups do not cover the model")
    gain = pd.Series(model.booster.feature_importance("gain"), model.features)
    rng, rows = np.random.default_rng(20261225), []
    for name, columns in groups.items():
        results = []
        for _ in range(5):
            shuffled = valid.copy()
            shuffled[columns] = valid[columns].to_numpy(object)[rng.permutation(len(valid))]
            shuffled = shuffled.astype(valid.dtypes.to_dict())
            results.append(counts(score(shuffled), V2_THRESHOLD))
        rows.append({"group": name, "gain_share": float(gain[columns].sum() / gain.sum()),
                     "tp_after_permutation": float(np.mean([r["tp"] for r in results])),
                     "fp_after_permutation": float(np.mean([r["fp"] for r in results]))})
    pd.DataFrame(rows).to_csv(output / "v2_dependence.csv", index=False, encoding="utf-8-sig", float_format="%.6g", lineterminator="\n")
    streams = {"DEV-202": root / "FINK_FDS_V4/data/development_validation/DEV-202.parquet",
               "DEV-411": root / "FINK_FDS_V4/data/development_validation/DEV-411.parquet",
               "NOVEL-613": root / "FINK_FDS_V5/phase2_20261211/data/NOVEL-613_events.parquet"}
    shift = []
    for name, frame in {"V2-validation": valid, **{k: None for k in streams}}.items():
        if frame is None:
            raw = pd.read_parquet(streams[name])
            raw = raw.set_index("request_id") if "request_id" in raw else raw
            raw["to_account_no"] = raw.to_account_no.astype("string")
            for column in ("created_at", "processed_at"):
                raw[column] = raw[column].astype("datetime64[ns]")
            frame = raw[["amount", "request_type", "target", "split"]].join(rebuild_legacy(raw)).join(compute_features(raw))
            frame = frame[frame.split.eq("validation")]
        for label in (0, 1):
            for feature in [f for f in model.features if f != "request_type"]:
                a, b = (z.loc[z.target.eq(label), feature].to_numpy(float) for z in (train, frame))
                shift.append({"dataset": name, "target": label, "feature": feature, "gain_share": gain[feature] / gain.sum(),
                              "train_median": np.nanmedian(a), "median": np.nanmedian(b) if (~np.isnan(b)).any() else None,
                              "ks": ks(a, b)})
    pd.DataFrame(shift).to_csv(output / "v2_shift.csv", index=False, encoding="utf-8-sig", float_format="%.6g", lineterminator="\n")
    (output / "v2_reproduction.json").write_text(json.dumps(facts, indent=1) + "\n", encoding="utf-8")
    print(json.dumps(facts), pd.DataFrame(rows).to_string(), sep="\n")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("step", choices=("twins", "clock", "v2"))
    parser.add_argument("args", nargs="+")
    step, args = vars(parser.parse_args()).values()
    if step == "twins":
        twins(Path(args[0]), int(args[1]), float(args[2]), Path(args[3]))
    elif step == "v2":
        Path(args[1]).mkdir(parents=True, exist_ok=True)
        v2_check(Path(args[0]), Path(args[1]))
    else:
        rows = [row for path in sorted(Path(args[0]).glob("*.parquet")) for row in clock_rows(path)]
        table = pd.concat([pd.DataFrame(tidy([{k: v for k, v in r.items() if k != "dataset"}], r["dataset"])) for r in rows])
        table.to_csv(args[1], index=False, encoding="utf-8-sig", float_format="%.6g", lineterminator="\n")


if __name__ == "__main__":
    main()
