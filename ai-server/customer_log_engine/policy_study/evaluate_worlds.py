"""One evaluation of the frozen rules on the frozen worlds. Transfers only, customers as the unit.

python -m customer_log_engine.policy_study.evaluate_worlds <measured folder> <output folder>
"""
import argparse
from concurrent.futures import ProcessPoolExecutor
from pathlib import Path

import numpy as np
import pandas as pd

from .policies import load_policy
from .study import Data, TX, tidy
from .worlds import SETTINGS

DRAWS = 2000


def pooled(folder, condition):
    parts = []
    for seed in SETTINGS["rule_evaluation"]["seeds"]:
        part = pd.read_parquet(Path(folder) / f"{seed}-{condition}.parquet")
        parts.append(part.assign(account=str(seed) + "-" + part.account.astype(str), seed=seed))
    return pd.concat(parts)


def compare(d, flag):
    """The policy against the same model with a lower cut-off, at equal alerts and at equal recall."""
    _, block = np.unique(-d.frame.v2.to_numpy(), return_inverse=True)

    def once(w):
        size, tp = (np.r_[0, np.cumsum(np.bincount(block, x))] for x in (w, w * d.y))
        alerts, found = (w * flag).sum(), (w * flag * d.y).sum()
        reached, first = np.unique(tp, return_index=True)
        return found - np.interp(alerts, size, tp), np.interp(found, reached, size[first]) - alerts

    point = once(np.ones(len(d.y)))
    draws = np.array([once(w[d.account]) for w in d.weights])
    return {"gain_tp_same_alerts": point[0], "gain_tp_same_alerts_95": list(np.quantile(draws[:, 0], (.025, .975))),
            "saved_fp_same_recall": point[1], "saved_fp_same_recall_95": list(np.quantile(draws[:, 1], (.025, .975)))}


def evaluate(folder, condition):
    d = Data(condition, pooled(folder, condition), load_policy(), DRAWS)
    chosen = {"V2": d.v2, "V2_TX05": d.v2 | d.hit["TX05"],
              "P3": d.v2 | d.hit["TX05"] | (d.causes(TX) >= d.policy["min_causes"])}
    rows = []
    for name, flag in chosen.items():
        row = {"policy": name, **d.metrics(flag)}
        if name != "V2":
            row.update(compare(d, flag))
            # As many extra alerts as the policy, placed at random among the requests V2 let pass.
            extra, rest = int((flag & ~d.v2).sum()), ~d.v2
            row["random_added_tp"] = extra * float((rest & (d.y == 1)).sum() / rest.sum())
        rows.append(row)
    views = {"FAMILY_" + s: (d.frame.scenario == s).to_numpy() | (d.y == 0) for s in sorted(set(d.frame.scenario) - {"normal"})}
    unusual = d.frame.unusual_time.to_numpy(bool)
    views |= {"TIME_UNUSUAL": unusual | (d.y == 0), "TIME_USUAL": ~unusual}
    views |= {"CLOCK_" + s: (d.frame.clock == s).to_numpy() for s in sorted(set(d.frame.clock))}
    support = d.frame.support.to_numpy()
    views |= {"HISTORY_UNDER_10": support < 10, "HISTORY_10_29": (support >= 10) & (support < 30), "HISTORY_30_UP": support >= 30}
    views |= {f"SEED_{s}": (d.frame.seed == s).to_numpy() for s in sorted(set(d.frame.seed))}
    parts = [{"policy": name, "segment": k, **d.metrics(flag, w)} for k, w in views.items()
             for name, flag in {"V2": d.v2, "TX05": d.hit["TX05"], "V2_TX05": chosen["V2_TX05"]}.items() if (w & (d.y == 1)).any()]
    return tidy(rows, condition), tidy(parts, condition)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("folder", type=Path)
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    names = list(SETTINGS["rule_evaluation"]["conditions"])
    with ProcessPoolExecutor(len(names)) as pool:
        results = list(pool.map(evaluate, [args.folder] * len(names), names))
    args.output.mkdir(parents=True, exist_ok=True)
    for i, name in enumerate(("independent_policies", "independent_segments")):
        pd.DataFrame([row for r in results for row in r[i]]).to_csv(
            args.output / f"{name}.csv", index=False, encoding="utf-8-sig", float_format="%.6g", lineterminator="\n")


if __name__ == "__main__":
    main()
