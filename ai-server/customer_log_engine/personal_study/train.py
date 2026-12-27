"""One shared LightGBM for all customers. Compares inputs, never the operating model.

python -m customer_log_engine.personal_study.train <measured folder> <output folder> pilot|final
"""
import argparse
import json
from pathlib import Path
from time import perf_counter

import lightgbm as lgb
import numpy as np
import pandas as pd

from .features import BEHAVIOUR, GROUPS, PRIOR, RULE_INPUTS, TX
from ..policy_study.policies import load_policy
from ..policy_study.study import V2_THRESHOLD

PLAN = json.loads(Path(__file__).with_name("plan.json").read_text(encoding="utf-8"))
CONFIG = json.loads((Path(__file__).resolve().parents[2] / "models/FINK_FDS_V2/config/model_config.json").read_text(encoding="utf-8"))
SAVED = CONFIG["models"][CONFIG["recommended_model"]]
# Transfers only, so the request type is constant and carries nothing.
BASE = ["amount"] + ["v2_" + f for f in SAVED["features"] if f not in ("amount", "request_type")]
INPUTS = {"M1": BASE, "M2": BASE + BEHAVIOUR, "M3": BASE + RULE_INPUTS, "M4": BASE + BEHAVIOUR + RULE_INPUTS}
ABLATION = {f"M2_NO_{g}": [f for f in INPUTS["M2"] if f not in names] for g, names in GROUPS.items()}
# Same structure limits as the saved model. Only the number of trees is chosen, on the development customers.
PARAMS = {k: SAVED["parameters"][k] for k in ("num_leaves", "max_depth", "min_child_samples", "colsample_bytree")}
PARAMS |= {"objective": "binary", "learning_rate": .05, "metric": "average_precision", "verbosity": -1, "num_threads": 6,
           "deterministic": True, "force_row_wise": True}


def load(folder, part, condition=None):
    spec, frames = PLAN[part], []
    for seed in spec["seeds"]:
        frame = pd.read_parquet(Path(folder) / f"{seed}-{condition or spec['condition']}.parquet")
        frames.append(frame.assign(customer=f"{seed}-" + frame.account.astype(str), seed=seed))
    out = pd.concat(frames)
    out = out[(out.day >= spec["days"][0]) & (out.day < spec["days"][1])].reset_index(drop=True)
    causes, policy = {}, load_policy()["causes"]
    for rule in TX:
        # A rule that could not be checked stays unknown instead of looking like a pass.
        out["rule_" + rule] = out[rule].where(out[rule] >= 0).astype(float)
        causes.setdefault(policy[rule], []).append(rule)
    out["rule_causes"] = sum((out[rules] == 1).any(axis=1).astype(int) for rules in causes.values())
    return out


def fit(train, dev, columns, seed, rounds=600):
    data = lgb.Dataset(train[columns], train.y)
    return lgb.train({**PARAMS, "seed": seed}, data, rounds, [lgb.Dataset(dev[columns], dev.y, reference=data)],
                     callbacks=[lgb.early_stopping(60, verbose=False)])


class Bench:
    """Customers are the bootstrap unit. Tied scores enter as an expected share."""

    def __init__(self, frame, draws):
        self.y = frame.y.to_numpy(int)
        _, self.customer = np.unique(frame.customer, return_inverse=True)
        n = self.customer.max() + 1
        self.weights = np.random.default_rng(20261225).multinomial(n, np.full(n, 1 / n), draws)

    def curve(self, block, w):
        return tuple(np.r_[0, np.cumsum(np.bincount(block, x))] for x in (w, w * self.y))

    def at(self, score, alert_share, recall):
        """Found at a share of alerts, and false alarms at a recall. One row per draw, the first is the data itself."""
        _, block = np.unique(-score, return_inverse=True)
        out = []
        for w in [None, *self.weights]:
            w = np.ones(len(self.y)) if w is None else w[self.customer]
            size, tp = self.curve(block, w)
            reached, first = np.unique(tp, return_index=True)
            need = recall * tp[-1]
            out.append((np.interp(alert_share * size[-1], size, tp), np.interp(need, reached, size[first]) - need, tp[-1], size[-1]))
        return np.array(out)


def describe(result):
    found, false, positives, total = result[0]
    recall, fpr = result[:, 0] / result[:, 2], result[:, 1] / (result[:, 3] - result[:, 2])
    span = lambda x: list(np.quantile(x[1:], (.025, .975))) if len(x) > 1 else [None, None]
    names = {"tp_at_alerts": found, "recall_at_alerts": recall[0], "precision_at_alerts": found / (total * PLAN["alert_share"]),
             "fp_at_recall": false, "fpr_at_recall": fpr[0], "positives": positives, "n": total}
    for key, values in (("recall_at_alerts", recall), ("fpr_at_recall", fpr)):
        names[key + "_low"], names[key + "_high"] = span(values)
    return names


def difference(a, b):
    """a minus b on the same customers and the same draws."""
    d = a[:, :2] - b[:, :2]
    low, high = np.quantile(d[1:], (.025, .975), axis=0)
    return {"more_tp": d[0, 0], "more_tp_low": low[0], "more_tp_high": high[0],
            "more_fp": d[0, 1], "more_fp_low": low[1], "more_fp_high": high[1]}


def average_precision(y, score):
    from sklearn.metrics import average_precision_score
    return float(average_precision_score(y, score))


def pilot(folder, output):
    rows, started = [], perf_counter()
    for condition in (PLAN["train"]["condition"], *PLAN["extra_conditions"]):
        train, dev = (load(folder, k, condition) for k in ("train", "dev"))
        bench = Bench(dev, 0)
        rows.append({"condition": condition, "model": "M0", "seed": None, "trees": SAVED["trees"], "ap": average_precision(dev.y, dev.v2),
                     **describe(bench.at(dev.v2.to_numpy(), PLAN["alert_share"], PLAN["recall"]))})
        for name, columns in {**INPUTS, **ABLATION}.items():
            for seed in PLAN["model_seeds"] if name in INPUTS else PLAN["model_seeds"][:1]:
                model = fit(train, dev, columns, seed)
                score = model.predict(dev[columns])
                rows.append({"condition": condition, "model": name, "seed": seed, "trees": model.best_iteration,
                             "ap": average_precision(dev.y, score), **describe(bench.at(score, PLAN["alert_share"], PLAN["recall"]))})
        print(condition, "train", len(train), int(train.y.sum()), "dev", len(dev), int(dev.y.sum()), "seconds", round(perf_counter() - started, 1))
    save(rows, output, "personal_pilot")


def save(rows, output, name):
    table = pd.DataFrame(rows)
    table.to_csv(output / f"{name}.csv", index=False, encoding="utf-8-sig", float_format="%.6g", lineterminator="\n")
    return table


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("folder", type=Path)
    parser.add_argument("output", type=Path)
    parser.add_argument("step", choices=("pilot", "final"))
    args = parser.parse_args()
    args.output.mkdir(parents=True, exist_ok=True)
    if args.step == "pilot":
        pilot(args.folder, args.output)
    else:
        from .final import final
        final(args.folder, args.output)


if __name__ == "__main__":
    main()
